package com.kennyb1201.kbstream.ui.components

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The walk-quiet gate's wiring (2026-12-06): who arms it, who asks it, and what
 * the paste reads it by.
 *
 * [WalkQuietGateTest] pins the arithmetic. This file pins the three links that
 * can be silently missing without a single line of arithmetic changing:
 *
 *  - a step must arm the window, and it must be armed where EVERY screen's walk
 *    already funnels through ([TrackFocusSteps]) rather than at one call site;
 *  - a hold arms it too, per frame, because a glide moves no focus and is the
 *    gesture that most needs the device's attention;
 *  - a bulk pass must ASK. The local next-up walk is the one that mattered in
 *    the field paste (`cwload ... walk=+57056ms rows=2595` beside a
 *    `frame: home-walk p50=33ms`), and it asks before taking its permit so
 *    standing aside never holds a slot.
 *
 * Each of them is a wiring decision that compiles either way, which is exactly
 * why the source is the only place to pin it.
 */
class WalkQuietWiringContractTest {

    private val sourceRoot: File by lazy { findSourceRoot() }

    private fun findSourceRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }

    private fun source(path: String): String {
        val file = File(sourceRoot, path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    /** The text between two markers, so a test names one function's body. */
    private fun between(text: String, start: String, end: String): String {
        val at = text.indexOf(start)
        assertTrue("marker not found: $start", at >= 0)
        val rest = text.substring(at + start.length)
        val stop = rest.indexOf(end)
        assertTrue("end marker not found after $start: $end", stop >= 0)
        return rest.substring(0, stop)
    }

    private fun occurrences(haystack: String, needle: String): Int {
        var count = 0
        var index = haystack.indexOf(needle)
        while (index >= 0) {
            count++
            index = haystack.indexOf(needle, index + needle.length)
        }
        return count
    }

    @Test
    fun `a focus step arms the quiet window`() {
        val meter = source("com/kennyb1201/kbstream/ui/components/ScrollFrameMeter.kt")
        val walk = between(
            meter,
            "fun TrackFocusSteps(",
            "/**\n * The label one walk reports under"
        )
        assertTrue(
            "the step itself is the press, so it is where the window is armed",
            walk.contains("walkQuiet.noteMotion()")
        )
    }

    @Test
    fun `a hold arms it on its own frames, because a glide moves no focus`() {
        val glide = source("com/kennyb1201/kbstream/ui/home/HoldToGlide.kt")
        assertEquals(
            "the start and every frame of the hold",
            2,
            occurrences(glide, "walkQuiet.noteMotion()")
        )
        val loop = between(glide, "while (isActive) {", "if (!listHasFocus)")
        assertTrue(
            "a long hold has to keep the window open, not open one 400ms one",
            loop.contains("walkQuiet.noteMotion()")
        )
    }

    @Test
    fun `the local next-up walk stands aside inside its own permit`() {
        val viewModel = source("com/kennyb1201/kbstream/ui/home/HomeViewModel.kt")
        // Anchored on the pass's own semaphore, not on `val built` - the file
        // builds several lists, and the first `val built` is a different pass.
        val build = between(
            viewModel,
            "val semaphore =\n            Semaphore(LOCAL_NEXT_UP_CONCURRENCY)",
            "onWalk(\n            LocalNextUpWalk("
        )
        val yields = build.indexOf("yieldToWalk()")
        val permit = build.indexOf("semaphore.withPermit {")
        val timed = build.indexOf("runCatchingCancellable {")
        assertTrue("the walk's build must ask", yields >= 0)
        assertTrue("and it must still take the pass's permit", permit >= 0)
        assertTrue(
            "the ask is INSIDE the permit: the pass stands still, rather than " +
                "five workers queueing behind one wait",
            permit < yields
        )
        assertTrue(
            "and before the timing span, so a stand-aside is never charged to a " +
                "candidate's build time",
            yields < timed
        )
        assertEquals(
            "one ask per candidate, at the item boundary",
            1,
            occurrences(build, "yieldToWalk()")
        )
    }

    @Test
    fun `the paste prints what the gate did`() {
        val diagnostics = source("com/kennyb1201/kbstream/data/reporting/Diagnostics.kt")
        assertTrue(
            "the report has to carry the counters, or a paste cannot say whether " +
                "anything stood aside",
            diagnostics.contains("walkQuiet.line()")
        )
        val report = source("com/kennyb1201/kbstream/ui/components/WalkQuiet.kt")
        assertTrue(
            "a yield re-reads the window after every wait, so a hold keeps the " +
                "pass waiting instead of costing it one 400ms pause",
            report.contains("while (waited < maxWaitMs)") &&
                report.contains("val wait = waitMs(capMs = maxWaitMs - waited)")
        )
        assertTrue(
            "the time it actually waited is what the paste reports",
            report.contains("if (waited > 0L) noteYield(waited)")
        )
        assertTrue(
            "and a still viewer is not a yield at all",
            report.contains("if (waitMs(maxWaitMs) <= 0L) return")
        )
    }
}
