package com.kennyb1201.kbstream.data.reporting

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The watched-episode legs and their merge are IN the diagnostics paste (spec
 * 2026-12-02).
 *
 * [WatchedKeysTrace]'s KDoc promised the next field paste would say which leg
 * went quiet, and it did not: `logWatchedLeg` wrote to logcat only, which a
 * release APK does not carry, and no line recorded what the merge published. A
 * report of "the eye is lit but every episode card is bare" therefore arrived
 * with nothing in it that could name the cause.
 *
 * Source pins, like the module's other wiring contracts, because the view model
 * is an Android class the JVM harness cannot instantiate.
 */
class WatchedKeysTraceContractTest {

    private fun mainRoot(): File {
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, prefix + "src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private fun source(path: String): String = File(mainRoot(), path).readText()

    private val viewModel =
        "com/kennyb1201/kbstream/ui/detail/DetailViewModel.kt"

    @Test
    fun `every leg result feeds the trace, not only logcat`() {
        val body = source(viewModel)

        assertTrue(
            "logWatchedLeg must record the leg's outcome for the paste",
            body.contains("WatchedKeysTrace.noteLeg(leg, episodes, cause, detail = origin)")
        )
        assertTrue(
            "and an answered leg says how it was obtained: `cached` for a " +
                "replayed set, `partial` for the pages an unfinished walk " +
                "landed (2026-12-02)",
            body.contains("origin = if (episodes != null) bingecatAnswerOrigin else null") &&
                body.contains("bingecatAnswerOrigin = \"cached\"") &&
                body.contains("bingecatAnswerOrigin = \"partial\"")
        )
        // The logcat copy stays: it is what a debug build and the leg's own
        // narrative use.
        assertTrue(
            "the logcat line stays beside the trace, and carries the same marker",
            body.contains("\"watched leg \$leg answered=\${episodes.size}\" +") &&
                body.contains("(origin?.let { \" (\$it)\" } ?: \"\")")
        )
    }

    @Test
    fun `both publish branches say what they published`() {
        val body = source(viewModel)
        val calls = Regex("""WatchedKeysTrace\.notePublish\(""").findAll(body).count()

        assertTrue(
            "the hold path and the replace path each report (found $calls)",
            calls >= 2
        )
        assertTrue(
            "a held publish must not claim a swap",
            body.contains("replaced = false")
        )
        assertTrue(
            "a replacing publish must claim the swap",
            body.contains("replaced = true")
        )
    }

    @Test
    fun `a new title clears the legs it did not read`() {
        val body = source(viewModel)

        assertTrue(
            "the full load's wipe resets the line for the new title",
            body.contains("WatchedKeysTrace.beginLoad()")
        )
    }

    @Test
    fun `the report prints the line`() {
        val diagnostics =
            source("com/kennyb1201/kbstream/data/reporting/Diagnostics.kt")

        assertTrue(
            "Diagnostics must append the watched line to the paste",
            diagnostics.contains("WatchedKeysTrace.summary()?.let { report.appendLine(it) }")
        )
    }
}
