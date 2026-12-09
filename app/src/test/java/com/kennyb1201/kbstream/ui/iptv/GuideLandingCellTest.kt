package com.kennyb1201.kbstream.ui.iptv

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A landing never stops in a hole (spec 2026-12-09).
 *
 * The third field paste (TCL, 0.9.723): RIGHT out of the channel column landed
 * on a `gap|tvg:dummy-...` cell, and the walk kept reporting `cell=null` while
 * the rows it crossed had programmes. A gap is the blank drawn to fill the
 * picture, so a landing in one reads as focus lost to nothing - and the press as
 * swallowed, which is what "scrolling through the guide is still messed up"
 * looked like from the couch.
 *
 * [landingCell] is the one rule keeping a landing on a programme, and it is pure,
 * so these cases run on the JVM. The exception is pinned with them: a row whose
 * every cell is a gap is a deliberate stop (spec 2026-11-12), so its gap stays a
 * landing rather than the press falling back to the channel column.
 */
class GuideLandingCellTest {

    private val minute = 60_000L
    private val base = 1_800_000_000_000L

    private fun program(start: Long, end: Long, title: String = "Programme") = GridCell(
        id = GridCell.cellId("c1", start, end, gap = false),
        channelKey = "c1",
        startUtcMillis = start,
        endUtcMillis = end,
        title = title
    )

    private fun gap(start: Long, end: Long) = GridCell(
        id = GridCell.cellId("c1", start, end, gap = true),
        channelKey = "c1",
        startUtcMillis = start,
        endUtcMillis = end
    )

    @Test
    fun `a hole between two programmes lands on the next one`() {
        val first = program(base, base + 30 * minute)
        val hole = gap(base + 30 * minute, base + 40 * minute)
        val next = program(base + 40 * minute, base + 70 * minute)
        val landed = landingCell(listOf(first, hole, next), hole)
        assertEquals(
            "the press lands on a programme, and forward is the one it was going",
            next,
            landed
        )
    }

    @Test
    fun `a hole before the first programme lands on the next one`() {
        val hole = gap(base, base + 10 * minute)
        val next = program(base + 10 * minute, base + 40 * minute)
        assertEquals(next, landingCell(listOf(hole, next), hole))
    }

    @Test
    fun `a hole after the last programme lands on the last one`() {
        val only = program(base, base + 30 * minute)
        val hole = gap(base + 30 * minute, base + 60 * minute)
        assertEquals(only, landingCell(listOf(only, hole), hole))
    }

    @Test
    fun `a real programme is its own landing, untouched`() {
        val first = program(base, base + 30 * minute)
        val second = program(base + 30 * minute, base + 60 * minute)
        assertSame(
            "a press that asked for a programme gets that programme",
            first,
            landingCell(listOf(first, second), first)
        )
    }

    @Test
    fun `a row with nothing but holes keeps its gap as the landing`() {
        val hole = gap(base, base + 60 * minute)
        assertSame(
            "an empty channel is a deliberate stop, so its gap is the landing",
            hole,
            landingCell(listOf(hole), hole)
        )
    }

    // ── The wiring: both landing paths run through the rule ────────────────

    private fun source(path: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) {
                    val file = File(candidate, path)
                    assertTrue("source missing: $file", file.isFile)
                    return file.readText()
                }
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private val grid by lazy {
        source("com/kennyb1201/kbstream/ui/iptv/GuideGridView.kt")
    }

    @Test
    fun `every landing path asks the rule first`() {
        assertTrue(
            "a press handoff resolves its cell through the rule",
            grid.contains("val landing = cell?.let { landingCell(row.cells, it) }")
        )
        assertTrue(
            "and the deferred landing does the same before it scrolls",
            grid.contains("}?.let { resolved -> landingCell(row.cells, resolved) }")
        )
        assertTrue(
            "a substitution is traced, so the next paste says why the landing moved",
            grid.contains("grid landing substitute")
        )
        assertFalse(
            "and no landing path hands a raw pressed cell straight to a requester",
            grid.contains("cellRequesters[cell.id]")
        )
    }
}
