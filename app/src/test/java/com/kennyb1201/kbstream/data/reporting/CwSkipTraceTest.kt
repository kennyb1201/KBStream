package com.kennyb1201.kbstream.data.reporting

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The `cw.skip` line (spec 2026-12-11, CW unmark F5).
 *
 * The field paste for the unmark report had no line about the show that was
 * missing from Continue Watching - no `cw.filter`, no `cwload` stage, nothing -
 * so a local history row, a tracker leg still tallying the cleared episodes, a
 * suppression mark and a wrong episode total all looked the same from a paste.
 *
 * One line per show kept out of the rail, ids and counts only, with its own
 * prefix so the reader does not need the load's build ids.
 */
class CwSkipTraceTest {

    @Test
    fun `a skipped show is recorded with its reason`() {
        CwLoadTrace.resetSkips()
        CwLoadTrace.noteSkip(
            "show=tmdb:101 furthest=S1E4 card=S1E5 keys=3 reason=tracker-card-locally-finished"
        )

        assertEquals(
            listOf(
                "show=tmdb:101 furthest=S1E4 card=S1E5 keys=3 " +
                    "reason=tracker-card-locally-finished"
            ),
            CwLoadTrace.skipLines()
        )
    }

    @Test
    fun `the buffer keeps the newest reasons`() {
        CwLoadTrace.resetSkips()
        repeat(40) { CwLoadTrace.noteSkip("show=tt$it furthest=unknown reason=test") }

        val lines = CwLoadTrace.skipLines()
        assertEquals(24, lines.size)
        assertTrue("the newest line is last", lines.last().startsWith("show=tt39 "))
        assertTrue("the oldest are dropped", lines.none { it.startsWith("show=tt0 ") })
    }
}
