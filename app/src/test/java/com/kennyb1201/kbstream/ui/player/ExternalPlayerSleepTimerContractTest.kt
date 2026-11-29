package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The sleep timer on the external player (spec 2026-11-29).
 *
 * The timer is one process-wide [SleepTimer], armed from an in-app player's
 * settings panel. The external engine cannot pause, fade or stop the app it
 * handed off to - an `ACTION_VIEW` launch has no control API - so the most it
 * can do is refuse to chain on its own: no Up Next card, no recommendations row,
 * no next episode. Before this spec it did none of that: `git grep -i sleep`
 * over the activity returned nothing, while the two in-app engines carry dozens
 * of matches, so an "end of episode" timer armed in Exo was silently ignored by
 * the external player and the late-night loop ran on.
 *
 * Three decision points are pinned, plus the two things this activity must never
 * do (cancel a timer from the advance path, arm one at all). Source-level
 * because the activity builds Hilt repositories and needs an Android runtime -
 * the shape every player contract test in this repo takes.
 */
class ExternalPlayerSleepTimerContractTest {

    private val activity by lazy { playerSource("ExternalPlayerActivity.kt") }
    private val timer by lazy { playerSource("SleepTimer.kt") }

    private fun playerSource(file: String) =
        readSource("com/kennyb1201/kbstream/ui/player/$file")

    private fun readSource(path: String): String {
        val file = File(findSourceRoot(), path)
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

    /** One function's body: from its declaration to the next private member. */
    private fun function(declaration: String): String {
        val at = activity.indexOf(declaration)
        assertTrue("missing: $declaration", at >= 0)
        val body = activity.substring(at + declaration.length)
        val end = listOf("\n    /**", "\n    private ", "\n    internal ")
            .map { body.indexOf(it) }
            .filter { it > 0 }
            .minOrNull()
        return if (end == null) body else body.substring(0, end)
    }

    // ── F1: the NextUp countdown ─────────────────────────────────────────

    @Test
    fun `the countdown stops on an end-of-episode timer, every tick`() {
        val runnable = function("private val nextUpCountdownRunnable = object : Runnable {")

        assertTrue(
            "the in-app block, in the same words: an armed \"stop when this " +
                "episode ends\" must not auto-advance past itself",
            runnable.contains("if (sleepTimerBlocksAutoAdvance(SleepTimer.state.value)) {") &&
                runnable.contains("nextUpCountdownHeld = false") &&
                runnable.contains("nextUpCountdownRemaining = 0") &&
                runnable.contains("nextUpCountdown?.text = \"Stopping here - sleep timer\"")
        )
        assertTrue(
            "both timer returns happen BEFORE the countdown decrement and the " +
                "still-there count, so a held countdown never counts as an " +
                "unattended advance",
            runnable.indexOf("sleepTimerBlocksAutoAdvance(") in 0 until
                runnable.indexOf("nextUpCountdownRemaining--") &&
                runnable.indexOf("sleepTimerBlocksAutoAdvance(") in 0 until
                runnable.indexOf("setConsecutiveAutoplays(")
        )
    }

    @Test
    fun `a minutes deadline expiring inside the five-second window exits`() {
        val runnable = function("private val nextUpCountdownRunnable = object : Runnable {")

        assertTrue(
            "a deadline mode does not block a handoff, so the only place inside " +
                "the window that can see it fire is this tick",
            runnable.contains("sleepState.isArmed && !sleepState.stopsAtEndOfItem") &&
                runnable.contains("(sleepState.deadlineMs ?: Long.MAX_VALUE) -") &&
                runnable.contains("if (remaining <= 0L) {") &&
                runnable.contains("exitForSleepTimer()")
        )
        assertTrue(
            "and that exit is before the decrement too",
            runnable.indexOf("exitForSleepTimer()") in 0 until
                runnable.indexOf("nextUpCountdownRemaining--")
        )
    }

    // ── F2: the return gate ──────────────────────────────────────────────

    @Test
    fun `the conclude reads the deadline and exits before any panel`() {
        val conclude = function("private suspend fun concludeFromMeasurement(")

        assertTrue(
            "the deadline is read once, on the return - no KBStream code runs " +
                "against it while another app is in front",
            conclude.contains("val sleepDeadlineFired =") &&
                conclude.contains("(sleepState.deadlineMs ?: Long.MAX_VALUE) <= System.currentTimeMillis()")
        )
        assertTrue(
            "the finished branch files the completion first, then exits instead " +
                "of raising panels when the timer fired or forbids the handoff",
            conclude.indexOf("saveProgress(forceCompleted = true)") in 0 until
                conclude.indexOf("sleepDeadlineFired ||") &&
                conclude.contains("sleepTimerBlocksAutoAdvance(SleepTimer.state.value)") &&
                conclude.contains("exitForSleepTimer()") &&
                conclude.contains("showEndPanels()")
        )
        assertTrue(
            "and the mid-title branch cancels a fired timer rather than leaving " +
                "a dead deadline for the next session's tick",
            conclude.contains("if (sleepDeadlineFired) exitForSleepTimer() else finish()")
        )
        val live = conclude.substringAfter("if (isLiveChannel) {")
            .substringBefore("val measuredFinished")
        assertTrue(
            "the live return raises no panels, but the same dead deadline must " +
                "not survive it either",
            live.contains("if (sleepDeadlineFired) exitForSleepTimer() else finish()")
        )
    }

    @Test
    fun `the end panels are gated before either card`() {
        val panels = function("private fun showEndPanels() {")

        assertTrue(
            "the trigger site re-reads the rule rather than trusting its caller",
            panels.contains("if (sleepTimerBlocksAutoAdvance(SleepTimer.state.value)) {") &&
                panels.contains("exitForSleepTimer()")
        )
        assertTrue(
            "the gate comes before the TMDB lookup and before BOTH panels - the " +
                "recommendation row has no auto-advance, but offering it after " +
                "the viewer said stop is the same broken promise",
            panels.indexOf("sleepTimerBlocksAutoAdvance(") in 0 until
                panels.indexOf("showNextUpPanel(") &&
                panels.indexOf("sleepTimerBlocksAutoAdvance(") in 0 until
                panels.indexOf("showBecauseYouWatchedPanel(") &&
                panels.indexOf("sleepTimerBlocksAutoAdvance(") in 0 until
                panels.indexOf("airedNextEpisodeTarget(")
        )
    }

    @Test
    fun `the exit cancels, unhooks the countdown, says so, and saves nothing`() {
        val exit = function("private fun exitForSleepTimer() {")

        assertTrue("the timer is disarmed once honored", exit.contains("SleepTimer.cancel()"))
        assertTrue(
            "a countdown still ticking would chain into the next episode anyway",
            exit.contains("nextUpCountdownHandler.removeCallbacks(nextUpCountdownRunnable)")
        )
        assertTrue(
            "the in-app engines' own sentence is the only visible signal here - " +
                "this activity builds no PlayerChrome to carry a clock line",
            exit.contains("\"Sleep timer - playback stopped\"")
        )
        assertFalse(
            "both call sites run after concludeFromMeasurement saved: a save here " +
                "could only overwrite a just-filed completion with a resume point",
            exit.contains("saveProgress(")
        )
        assertTrue("and the session ends", exit.contains("finish()"))
    }

    // ── F3/F4: what this activity must NOT do ────────────────────────────

    @Test
    fun `the advance path never touches the timer`() {
        listOf(
            "private fun advanceToPendingNext(",
            "private fun launchNextEpisode("
        ).forEach { declaration ->
            val body = function(declaration)
            assertFalse(
                "$declaration must carry the timer by doing nothing: the next " +
                    "episode is a fresh activity reading the same singleton",
                body.contains("SleepTimer.")
            )
        }
        assertFalse(
            "no select and no arming surface: this activity honors a timer, it " +
                "never sets one",
            activity.contains("SleepTimer.select(") ||
                activity.contains("SleepTimerSection")
        )
    }

    @Test
    fun `the timer is cancelled in exactly one place`() {
        val cancels = Regex("SleepTimer\\.cancel\\(\\)").findAll(activity).count()
        assertEquals(
            "one cancel, in exitForSleepTimer: an advance-path cancel would " +
                "silently bless a press beating a timer that cannot be armed here",
            1,
            cancels
        )
        assertTrue(
            "and that one is the exit helper",
            function("private fun exitForSleepTimer() {").contains("SleepTimer.cancel()")
        )
    }

    // ── the comment that claimed this already worked ─────────────────────

    @Test
    fun `the sleep timer's own doc states what the external engine actually does`() {
        // The doc block immediately above the object, not the whole file.
        val doc = timer
            .substringBefore("internal object SleepTimer")
            .substringAfterLast("/**")

        assertFalse(
            "the old claim - enforced by whichever player is on screen - was " +
                "false for the external engine",
            doc.contains("It is also enforced by whichever player is on screen")
        )
        assertTrue(
            "the armed state is shared and survives a handoff without being carried",
            doc.contains("survives an engine handoff") && doc.contains("WITHOUT being carried")
        )
        assertTrue(
            "the in-app engines enforce mid-playback from their tick",
            doc.contains("once-a-second tick")
        )
        assertTrue(
            "and the external one only at the return, the panels and the countdown - " +
                "never pausing, fading or stopping the app it handed off to",
            doc.contains("concludeFromMeasurement") &&
                doc.contains("NextUp") &&
                doc.contains("never pauses, fades or stops the external app")
        )
    }
}
