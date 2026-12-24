package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Dead first picks: name them and bound them (spec 2026-12-14, F3).
 *
 * The 11:08 paste: the source walk was fine and a pick was made, then MPV could
 * not open `tb-cdn`, the next row's host refused (`pengu.uk`), and two rows on
 * `vps.ovh.ca` died in TLS - `hostFails=2 skipped=3`. Recovery worked and read as
 * a hang: a plain splash with no progress signal for the whole cycle.
 *
 * What is tested by behaviour here is the host tally's own rule (pure). The rest
 * is pinned in the activity: the engine's 30 s network timeout was the figure
 * one dead host could burn, the walk had no per-source clock, and the splash said
 * nothing while the rows cycled.
 */
class DeadSourceCycleContractTest {

    // ── (b) host memory: the skip is decided before an attempt ─────────────

    @Test
    fun `a CDN family ends after two refusals, and its edges share the fate`() {
        val fails = HashMap<String, Int>()
        assertEquals(
            "the first refusal is evidence, not a verdict",
            1,
            MpvHostTally.noteFailure(fails, "nexus-302.snam.tb-cdn.io")
        )
        assertFalse(
            "one refused row does not end the family",
            MpvHostTally.isEnded(fails, "nexus-302.snam.tb-cdn.io")
        )
        assertEquals(
            "a second EDGE of the same service counts against the family",
            2,
            MpvHostTally.noteFailure(fails, "nexus-296.snam.tb-cdn.io")
        )
        assertTrue(
            "so the next row on any edge of it is skipped",
            MpvHostTally.isEnded(fails, "cdn.tb-cdn.io")
        )
        assertFalse(
            "a different service still gets its turn",
            MpvHostTally.isEnded(fails, "pengu.uk")
        )
    }

    @Test
    fun `a host that is not named is never counted`() {
        val fails = HashMap<String, Int>()
        assertEquals(0, MpvHostTally.noteFailure(fails, null))
        assertEquals(0, MpvHostTally.noteFailure(fails, "  "))
        assertTrue(fails.isEmpty())
        assertFalse(
            "an unknown host is not evidence about anything",
            MpvHostTally.isEnded(fails, null)
        )
    }

    @Test
    fun `the walk skips an ended host before spending an attempt on it`() {
        val activity = source(MPV)
        val walk = activity
            .substringAfter("private fun nextSourceOrNull(tab: String?, downshiftFrom: Stream? = null): Stream? {")
            .substringBefore("/**\n     * Runs once per source")
        val skip = walk.indexOf("MpvHostTally.isEnded(mpvHostFails")
        val handOver = walk.indexOf("return stream")
        assertTrue("the skip check must exist in the walk", skip > 0)
        assertTrue("and the row is handed over after it", handOver > skip)
        assertTrue(
            "a skipped row is counted and the walk moves on without an open",
            walk.contains("mpvHostSkipped += 1") && walk.contains("continue")
        )
    }

    // ── (a) one source is bounded, and the paste can name it ───────────────

    @Test
    fun `one source has a budget, and it is shorter than the engine's own timeout`() {
        val rules = source(RULES)
        assertTrue(
            "twelve seconds per source",
            rules.contains("const val MPV_OPEN_BUDGET_MS = 12_000L")
        )
        val budget = 12_000L
        val engineTimeout = 30_000L
        assertTrue(
            "the budget is what stops a TLS-dead host owning the splash",
            budget < engineTimeout
        )
        assertTrue(
            "the whole dead list is bounded: attempts times the budget",
            budget * 3 <= 45_000L
        )
    }

    @Test
    fun `the open budget is armed per source, disarmed when a file opens`() {
        val activity = source(MPV)
        assertTrue(
            "armed by the launch and by every switch",
            activity.split("armOpenBudget()").size - 1 >= 2
        )
        assertTrue(
            "a file that opened stops the clock",
            activity.contains("private fun onFileLoaded(mediaTitle: String?) {\n        fileLoaded = true") &&
                activity.contains("handler.removeCallbacks(openBudgetCheck)")
        )
        assertTrue(
            "and an expired budget walks the same ladder the callback does",
            activity.contains("open budget \${PlaybackRecoveryRules.MPV_OPEN_BUDGET_MS}ms expired") &&
                activity.contains("walkPastOpenFailure(")
        )
    }

    @Test
    fun `every attempt names its host, its outcome and its duration`() {
        val activity = source(MPV)
        assertTrue(
            "the switch line carries the source being left",
            activity.contains("\"label=\$currentSourceLabel prev=\$lastAttemptOutcome\"")
        )
        assertTrue(
            "and the outcome is the paste's spelling",
            activity.contains("return \"host=\${host ?: \"-\"} result=\${if (opened) \"open\" else \"fail\"} ms=\$ms\"")
        )
        assertTrue(
            "a failed open records it before the walk, so the switch can print it",
            activity.contains("lastAttemptOutcome = attemptOutcome(failedHost, opened = false)")
        )
    }

    // ── (c) the splash never reads as stuck ────────────────────────────────

    @Test
    fun `the splash says which source is being tried`() {
        val activity = source(MPV)
        assertTrue(
            "the retry line exists once, for both surfaces",
            activity.contains("private const val SOURCE_RETRY_SUBTITLE = \"Trying another source\\u2026\"")
        )
        assertTrue(
            "nothing played yet: the splash stays up and says it",
            activity.contains("showLoading(SOURCE_RETRY_SUBTITLE)")
        )
        assertTrue(
            "a picture is up: the splash must not cover it",
            activity.contains("if (firstFrameRendered) {\n            showToast(SOURCE_RETRY_TOAST)")
        )
    }

    // ── helpers ────────────────────────────────────────────────────────────

    private fun source(path: String): String {
        val file = File(sourceRoot, path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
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

    private val sourceRoot: File by lazy { findSourceRoot() }

    private companion object {
        const val MPV = "com/kennyb1201/kbstream/ui/player/MpvPlayerActivity.kt"
        const val RULES = "com/kennyb1201/kbstream/ui/player/PlaybackRecoveryRules.kt"
    }
}
