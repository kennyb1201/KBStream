package com.kennyb1201.kbstream.data.reporting

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rail pass reports its own split (2026-12-10).
 *
 * `homeRailReconcile=7885ms` in the launch breakdown is the total of a 2.5 s
 * settle, a stand-aside for the viewer's walk and the reads themselves. Both
 * waits are deliberate, so the only way to tell "the pass is slow" from "the
 * pass chose to wait" is for the pass to say which part is which - and the
 * stand-aside is the part only the pass can measure, because it happens inside
 * a yield that a caller-side stopwatch would blur into the reads.
 *
 * Pinned as wiring: the settle passes its constant, EVERY yield's wait is
 * added (a source left out would quietly report as work), and the line reaches
 * COPY DIAGNOSTICS beside the total it explains. No behaviour changes here.
 */
class RailReconcilePassWiringContractTest {

    private val pass = source("data/library/LibraryHomeRailReconcile.kt")
    private val diagnostics = source("data/reporting/Diagnostics.kt")

    @Test
    fun `the pass records settle, stand-aside, total, sources and prune`() {
        val body = pass.substringAfter("suspend fun runOnce(")
            .substringBefore("private suspend fun yieldToWalk")
        assertTrue(
            "the settle is the pass's own constant, printed as the constant it is",
            body.contains("settleMs = STARTUP_DELAY_MS")
        )
        assertTrue(
            "the stand-aside comes from the reads, the only place that knows which " +
                "yields actually waited",
            body.contains("stoodAsideMs = read.stoodAsideMs")
        )
        assertTrue(
            "and the total is measured around the whole pass, so the line agrees " +
                "with startup.homeRailReconcile",
            body.contains("totalMs = SystemClock.elapsedRealtime() - startedMs")
        )
        assertTrue(
            "the pin count and whether anything was dropped, so the line says what " +
                "the pass was over",
            body.contains("sources = wantedNow.size") && body.contains("pruned = pruned")
        )
    }

    @Test
    fun `every yield contributes its wait`() {
        // Since spec 2026-12-11 (F5) the sources read in parallel, so the yield
        // is not per leg any more: it is one call in [readOneSource], the one
        // path every source job goes through. A second copy would be a second
        // place to forget the count, which is what this pins.
        val calls = Regex("val walkWaited = yieldToWalk\\(\\)").findAll(pass).count()
        assertEquals(
            "one shared yield, in the one place every source job goes through",
            1,
            calls
        )
        assertTrue(
            "the yield returns what it waited instead of dropping it",
            pass.contains("private suspend fun yieldToWalk(): Long") &&
                pass.contains("return waited")
        )
        assertTrue(
            "and both waits - the hero lane and the walk - land on the pass's total",
            pass.contains("stoodAsideMs.addAndGet(heroWaited + walkWaited)")
        )
    }

    @Test
    fun `the split reaches the paste beside the figure it explains`() {
        assertTrue(
            "same `launch` section as the startup breakdown, because the total is " +
                "the line a thought about it starts from",
            diagnostics.contains("report.begin(\"launch\")") &&
                diagnostics.indexOf("RailReconcileTrace.line()") >
                diagnostics.indexOf("report.begin(\"launch\")")
        )
        assertTrue(
            "and the line is absent until a pass has finished, so a profile with " +
                "no remote list pinned adds nothing",
            diagnostics.contains("RailReconcileTrace.line()?.let { report.appendLine(it) }")
        )
    }

    private fun source(relative: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate =
                    File(dir, "${prefix}src/main/java/com/kennyb1201/kbstream/$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source not found above ${System.getProperty("user.dir")}: $relative")
    }
}
