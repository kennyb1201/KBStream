package com.kennyb1201.kbstream.data.iptv

import com.kennyb1201.kbstream.data.reporting.GuideTrace
import com.kennyb1201.kbstream.data.reporting.PerfTrace
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A slow entry that never draws a row must still say where it reached (spec
 * 2026-12-09, F1).
 *
 * The 0.9.737 paste reported `guide.entry=30359ms` - 31.6 s → 19.5 s → 14.0 s →
 * 30.4 s across four builds - and the only writer of that line is the first
 * window answer that carries programmes. So an entry that stalls, or one the
 * viewer leaves before it fills, wrote nothing at all, and the paste could not
 * name the stage that owned the wait. These pin the replacement: one line per
 * entry, only after the budget, carrying the stages that had FINISHED - which is
 * where the next reader looks for the stage that never did.
 */
class GuideEntryStallTraceTest {

    @After
    fun reset() {
        GuideEntryTrace.clockMs = { android.os.SystemClock.elapsedRealtime() }
        // Close any entry this class left armed. The trace is one object for the
        // whole JVM, and a test that keeps it open makes the next class's "nothing
        // is recorded before the guide is opened" case see a live entry.
        GuideEntryTrace.markEntry(atMs = 0L)
        GuideTrace.reset()
        PerfTrace.reset()
    }

    @Test
    fun `a stalled entry names the stages it reached`() {
        GuideTrace.reset()
        GuideEntryTrace.markEntry(atMs = 1_000L)
        GuideEntryTrace.clockMs = { 20_000L }

        GuideEntryTrace.markStage("snapshot", 2_900L)

        // F7: the interactive budget is missed long before the 8 s stall line,
        // so a 2 s line names the last finished stage first; the 8 s line still
        // follows for an entry that keeps waiting.
        assertTrue(
            "the missed interactive budget is named early, with its owner",
            GuideTrace.lines().any {
                it.startsWith("guide.entry interactive-pending=19000ms last=snapshot ")
            }
        )
        val line = GuideTrace.lines().single { it.startsWith("guide.entry pending=") }
        assertTrue("the wait is named", line.startsWith("guide.entry pending=19000ms"))
        assertTrue(
            "with the stage that finished, so the next stage is the suspect",
            line.contains("stages[snapshot=2900ms]")
        )
        assertTrue(
            "and nothing is recorded as a finished entry it never became",
            PerfTrace.latestByPrefix("guide.entry").isEmpty()
        )
    }

    @Test
    fun `a fast entry writes no pended line`() {
        GuideTrace.reset()
        GuideEntryTrace.markEntry(atMs = 1_000L)
        GuideEntryTrace.clockMs = { 2_400L }

        GuideEntryTrace.markStage("snapshot", 1_200L)

        assertTrue("a 1.4 s entry is not a stall", GuideTrace.lines().isEmpty())
    }

    @Test
    fun `one stall line per entry, and a new entry gets its own`() {
        GuideTrace.reset()
        GuideEntryTrace.markEntry(atMs = 1_000L)
        GuideEntryTrace.clockMs = { 20_000L }

        GuideEntryTrace.markStage("snapshot", 2_900L)
        GuideEntryTrace.markStage("matchCache", 11L)
        GuideEntryTrace.markFlag("warm=hit")
        assertEquals(
            "both pended lines are one-shots per entry",
            listOf("interactive-pending", "pending"),
            GuideTrace.lines().map { line ->
                when {
                    line.startsWith("guide.entry interactive-pending=") -> "interactive-pending"
                    line.startsWith("guide.entry pending=") -> "pending"
                    else -> "other"
                }
            }
        )

        GuideEntryTrace.clockMs = { 50_000L }
        GuideEntryTrace.markEntry(atMs = 40_000L)
        GuideEntryTrace.markFlag("warm=miss")
        assertEquals("a fresh entry starts un-pended", 4, GuideTrace.lines().size)
        assertTrue(
            "and its own stage list starts empty",
            GuideTrace.lines().last().endsWith("stages[warm=miss]")
        )
    }

    @Test
    fun `the warm flag rides the stage list, so a paste can read it`() {
        GuideTrace.reset()
        GuideEntryTrace.markEntry(atMs = 1_000L)
        GuideEntryTrace.clockMs = { 2_000L }

        GuideEntryTrace.markStage("snapshot", 0L)
        GuideEntryTrace.markFlag("warm=hit")

        // The closed-entry line is the one the field report quotes.
        GuideEntryTrace.onFirstRows(channels = 24, programs = 300, atMs = 2_000L)
        val line = GuideTrace.lines().single()
        assertTrue(
            "the snapshot's source is named beside its duration",
            line.contains("stages[snapshot=0ms warm=hit]")
        )
        assertFalse(
            "and it is one flag, not a repeated word on every line",
            line.contains("warm=hit warm=hit")
        )
    }
}
