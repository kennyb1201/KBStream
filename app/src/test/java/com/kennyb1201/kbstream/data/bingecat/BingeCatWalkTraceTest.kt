package com.kennyb1201.kbstream.data.bingecat

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The walk's own outcome line (spec 2026-12-08, F2).
 *
 * `historyWalk=3 historyPages=106 historyCached=0` is the paste this answers: it
 * says the cache never engaged, not why. The line names the outcome, whether the
 * run resumed, and whether a park is holding the next one back.
 */
class BingeCatWalkTraceTest {

    @After
    fun tearDown() = BingeCatWalkTrace.resetForTest()

    private fun source(relativePath: String): String {
        var dir: java.io.File? = java.io.File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = java.io.File(dir, "$prefix$relativePath")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relativePath")
    }

    @Test
    fun `nothing to walk prints nothing`() {
        assertNull("an install that never walked has no outcome", BingeCatWalkTrace.line())
    }

    @Test
    fun `a complete walk says so and counts its pages`() {
        BingeCatWalkTrace.record(
            pages = 30,
            result = BingeCatWalkTrace.Result.COMPLETE,
            resumed = false,
            parked = false,
            cached = 2
        )
        assertEquals(
            "bingecat walk: pages=30 outcome=complete resumed=0 parked=0 cached=2",
            BingeCatWalkTrace.line()
        )
    }

    @Test
    fun `a walk that died past its resume and is parked is fully described`() {
        val outcome = BingeCatWalkTrace.Outcome(
            pages = 35,
            result = BingeCatWalkTrace.Result.FAILED,
            resumed = true,
            parked = true,
            cached = 0
        )
        assertEquals(
            "bingecat walk: pages=35 outcome=failed resumed=1 parked=1 cached=0",
            BingeCatWalkTrace.line(outcome)
        )
    }

    @Test
    fun `the walk records its own answer, and the paste prints it`() {
        val repository = source(
            "src/main/java/com/kennyb1201/kbstream/data/bingecat/BingeCatRepository.kt"
        )
        assertTrue(
            "the repository records every outcome, including the park it arms",
            repository.contains("BingeCatWalkTrace.record(") &&
                repository.contains("bingeCatWalkParkMs(walkParkTag(token)) > 0L")
        )
        val diagnostics = source("src/main/java/com/kennyb1201/kbstream/data/reporting/Diagnostics.kt")
        assertTrue(
            "and the paste prints the line beside the leg counters, or the pairing " +
                "that makes historyCached=0 readable is lost",
            diagnostics.contains("BingeCatWalkTrace.line()")
        )
    }

    @Test
    fun `a truncation is not a failure and says which it was`() {
        val outcome = BingeCatWalkTrace.Outcome(
            pages = 5000,
            result = BingeCatWalkTrace.Result.TRUNCATED,
            resumed = false,
            parked = false,
            cached = 0
        )
        assertEquals(
            "the ceiling is named as a truncation, not as a dead page",
            "bingecat walk: pages=5000 outcome=truncated resumed=0 parked=0 cached=0",
            BingeCatWalkTrace.line(outcome)
        )
    }
}
