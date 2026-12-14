package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Coming back from the player must not cost the press that brought you back.
 *
 * The 2026-12-14 TCL paste (0.9.914) reports two things at once: "DETAILS in the
 * BYW popup took two presses to register" and "it took about a minute to open
 * the show details". The paste measures both:
 *
 *  - `input: presses=79 n=64 p50=95ms p95=429ms max=1425ms over33=51 stale=1` -
 *    nearly every press waited, and one press drew no frame inside a second.
 *  - `frame: detail-walk frames=16 p50=49ms p95=3366ms max=3366ms` beside
 *    `cwComposed=9097ms` / `home.cwRepaint=9099ms` on the same clock - Home was
 *    rebuilding every Continue Watching card while the title page was opening.
 *  - `detailload: addons=0ms tmdb=0ms simkl=0ms` - the page's data was cached, so
 *    nothing about the title itself was slow.
 *
 * So the wait was the work that ran ALONGSIDE the open, not the open. Two causes,
 * both pinned here:
 *
 * 1. Home raises ON_RESUME while it is still the composed screen, and the
 *    player's result moves the viewer to Detail one frame later. Its catch-up
 *    used to start inside that frame. It now waits one beat in an effect tied to
 *    the composition, so a resume that leaves Home never starts it.
 * 2. A skip prompt hiding handed focus to the video surface while the credits
 *    panel was up. The panel's own first-press rule then swallowed the press to
 *    park focus back inside it - "two presses to register".
 */
class PlayerReturnTransitionContractTest {

    private val home = source("ui/home/HomeScreen.kt")
    private val native = source("ui/player/NativePlayerActivity.kt")

    @Test
    fun `the resume only bumps a tick - the catch-up is not started in the callback`() {
        assertTrue(
            "the resume body is the tick and nothing else: anything more starts before " +
                "the result that leaves Home has been handled",
            home.contains("LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { homeResumeTick += 1 }")
        )
        assertFalse(
            "no ON_RESUME body in this file may call the rebuild directly - the " +
                "trailer's own resume effect is a different event and is not the catch-up",
            Regex("LifecycleEventEffect\\(\\s*Lifecycle\\.Event\\.ON_RESUME\\s*\\)\\s*\\{[^}]*refreshUpNext")
                .containsMatchIn(home)
        )
    }

    @Test
    fun `the catch-up waits a beat, so a resume that leaves Home cancels it`() {
        val effect = home.substringAfter("LaunchedEffect(homeResumeTick) {")
            .substringBefore("}")
        assertTrue(
            "a first composition is not a resume: tick 0 returns before the wait",
            effect.contains("if (homeResumeTick == 0) return@LaunchedEffect")
        )
        assertTrue(
            "the wait is what outlives the resume-to-Detail handover",
            effect.contains("delay(HOME_RESUME_CATCH_UP_DELAY_MS)")
        )
        assertTrue(
            "and the work itself is unchanged once the wait passes",
            effect.contains("viewModel.refreshUpNext()") &&
                effect.contains("viewModel.refreshWatchedStatusForCurrentRails()")
        )
        assertTrue(
            "the constant exists at file scope, beside the other Home budgets",
            home.contains("private const val HOME_RESUME_CATCH_UP_DELAY_MS = 600L")
        )
    }

    @Test
    fun `a hidden skip prompt parks focus in the credits panel, not under it`() {
        assertTrue(
            "the panel owns the D-pad while it is up, so it is offered the focus first",
            native.contains("if (creditsPanelForeground() && bywUi.focusFirst()) return")
        )
        assertTrue(
            "the surface is still the answer when the panel is not up, or has " +
                "nothing focusable yet",
            native.contains("playerView.requestFocus()")
        )
    }

    @Test
    fun `every skip-prompt hide goes through that one hand-back`() {
        val handBacks = Regex("if \\((wasFocused|btnSkipIntro\\.isFocused)\\) [^\\n]*")
            .findAll(native)
            .map { it.value }
            .toList()
        assertTrue(
            "both hides are in this file (the auto-skip post and the poller's fade-out)",
            handBacks.size >= 2
        )
        assertFalse(
            "and neither may park the focus on the surface directly: $handBacks",
            handBacks.any { it.contains("playerView.requestFocus()") }
        )
    }

    private fun assertEquals(message: String, expected: String, actual: String) {
        org.junit.Assert.assertEquals(message, expected.trim(), actual.trim())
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
