package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2026-11-17: the phone billboard keeps cycling while a pill holds focus.
 * 2026-11-30: the TV follows — its hold made the cycle invisible.
 *
 * Kenny picked the phone behaviour from the fork — "Let it cycle under focus
 * too" — and the requirement that comes with it is F2: removing the hold
 * re-opens the fight F5 was written to avoid, so the press has to resolve against
 * the page in front and focus has to travel to the new page's equivalent pill.
 *
 * The TV kept F5's hold until 2026-11-30, and on the TV it was self-defeating:
 * the hero is drawn only while focus is ON it, so the cycle ran only once the
 * hero had scrolled away and was held in the one window where it could be seen.
 * `ui/home/SpotlightHome.kt` now passes the phone's flag, taking the same
 * press/focus answers.
 *
 * What is pinned here is that wiring, and that nothing else moved: the default
 * is still the hold (a surface that has not opted out keeps it), the other
 * pauses are still in the cycle effect, and the sweep's own focus input (added
 * 2026-11-25) is the D-pad surface's - never the cycle's hold. The interactive
 * half — F2.1–F2.3, a page change forced under a focused pill — needs the
 * device; the press rule's arithmetic is covered in BillboardPressPageTest, and
 * this class claims no frame.
 */
class BillboardCycleUnderFocusContractTest {

    private val mobile by lazy {
        source("com/kennyb1201/kbstream/ui/mobile/HomeScreenMobile.kt")
    }
    private val spotlight by lazy { source("com/kennyb1201/kbstream/ui/home/SpotlightHome.kt") }

    private fun cycleEffect(): String =
        mobile.substringAfter("LaunchedEffect(\n        pagerState,\n        cycleMs,")
            .substringBefore("// The sweep and the entrance pause")

    // ── F1: the pause is gone on the phone ────────────────────────────────

    @Test
    fun `the cycle no longer pauses while a pill holds focus on the phone`() {
        val cycle = cycleEffect()
        assertTrue("the cycle effect exists", cycle.isNotEmpty())
        assertFalse(
            "no early return on the raw focus flag",
            cycle.contains("if (pillsFocused) return@LaunchedEffect")
        )
        assertFalse(
            "and the raw flag is not one of its keys: focusing a pill must not " +
                "re-enter or re-arm the timer",
            cycle.contains("        pillsFocused\n    ) {")
        )
        assertTrue(
            "the phone's billboard asks for no pill hold",
            mobile.contains("holdCycleWhilePillsFocused = false")
        )
        assertTrue(
            "and the hold is the derived value a caller can switch off",
            mobile.contains("val pillsHoldCycle = holdCycleWhilePillsFocused && pillsFocused") &&
                cycle.contains("if (pillsHoldCycle) return@LaunchedEffect")
        )
    }

    // ── F2: the old fight must not come back ──────────────────────────────

    @Test
    fun `a pill press resolves the page at press time`() {
        val row = mobile.substringAfter("val pageActions: @Composable () -> Unit = {")
            .substringBefore("Column(\n        // The frame (spec 2.7)")
        assertTrue("the pills exist", row.isNotEmpty())
        assertTrue(
            "Play resolves through the press-time rule",
            row.substringAfter("R.string.picker_play")
                .substringBefore("R.string.home_details")
                .let { play ->
                    play.contains("billboardPressPage(") &&
                        play.contains("currentIndex = pagerState.currentPage")
                }
        )
        assertTrue(
            "and so does Details",
            row.substringAfter("R.string.home_details")
                .let { details -> details.contains("billboardPressPage(") }
        )
        assertFalse(
            "no pill acts on a page captured when it took focus",
            row.contains("onClick = { currentPage?.let(onPlay) }") ||
                row.contains("onClick = { currentPage?.let(onDetails) }")
        )
        // The trailer pill's press already read the pager at press time.
        assertTrue(
            "the trailer press keeps its press-time index",
            row.contains("startTrailer(pagerState.currentPage)")
        )
    }

    @Test
    fun `focus lands on the equivalent pill of the new page`() {
        val effect = mobile.substringAfter("LaunchedEffect(pagerState.currentPage) {")
            .substringBefore("fun stopTrailer()")
        assertTrue(
            "the page change hands focus over",
            effect.contains("pillFocusFollowsPage && pill != null") &&
                effect.contains("landFocusOn(requester)")
        )
        assertTrue(
            "to the equivalent pill, by identity",
            effect.contains("BillboardPill.PLAY -> playPillRequester") &&
                effect.contains("BillboardPill.DETAILS -> detailsPillRequester") &&
                effect.contains("BillboardPill.TRAILER -> trailerPillRequester")
        )
        assertTrue(
            "with Play as the fallback when that page draws no such pill",
            effect.contains("if (!restored && pill != BillboardPill.PLAY) landFocusOn(playPillRequester)")
        )
        // Which pill the hand is on comes from the pill itself, not from a guess
        // at the row level.
        assertTrue(
            "each pill reports its own focus",
            mobile.contains("onFocused = { focusedPill = BillboardPill.PLAY }") &&
                mobile.contains("onFocused = { focusedPill = BillboardPill.DETAILS }") &&
                mobile.contains("onFocused = { focusedPill = BillboardPill.TRAILER }")
        )
        assertTrue(
            "and the row waits a frame before forgetting it, so the page change can " +
                "still hand it over",
            mobile.contains("if (!pillsFocused && focusedPill != null) {") &&
                mobile.contains("awaitFrame()")
        )
        assertFalse(
            "the hand-off is the billboard's, not each call site's: the TV gets it " +
                "from the flag, and re-implements no focus move of its own",
            spotlight.contains("pillFocusFollowsPage") ||
                spotlight.contains("landFocusOn")
        )
        assertTrue(
            "one definition of the follow, enabled by the flag",
            mobile.contains("val pillFocusFollowsPage = !holdCycleWhilePillsFocused")
        )
    }

    // ── F0 (2026-11-30): the TV passes the phone's flag ───────────────────

    /** The TV's billboard call, from its first argument to its last. */
    private fun spotlightCall(): String =
        spotlight.substringAfter("MobileBillboard(")
            .substringBefore("onPillUpPressed")

    @Test
    fun `the TV hero asks for no pill hold`() {
        val call = spotlightCall()
        assertTrue("the TV call site exists", call.isNotEmpty())
        assertTrue(
            "it passes the phone's flag, so a focused pill no longer freezes the page",
            call.contains("holdCycleWhilePillsFocused = false")
        )
        assertFalse(
            "and it does not ask for the hold back",
            call.contains("holdCycleWhilePillsFocused = true")
        )
        assertTrue(
            "nothing else in the call moved: the cycle is still the profile's own read",
            call.contains("cycleMs = billboardCycleMs") &&
                call.contains("pages = pages")
        )
        assertTrue(
            "the default is still the hold, for a surface that has not opted out",
            mobile.contains("holdCycleWhilePillsFocused: Boolean = true")
        )
    }

    @Test
    fun `with the flag off no pill can hold the TV's cycle`() {
        val cycle = cycleEffect()
        assertTrue(
            "the hold is the flag AND the focus - false && x is constant false, so a " +
                "pill cannot reach the early return on the TV",
            mobile.contains("val pillsHoldCycle = holdCycleWhilePillsFocused && pillsFocused") &&
                cycle.contains("if (pillsHoldCycle) return@LaunchedEffect")
        )
        assertFalse(
            "and the early return reads nothing else: no second focus gate sneaks in",
            cycle.contains("if (pillsFocused) return@LaunchedEffect") ||
                cycle.contains("if (holdCycleWhilePillsFocused") ||
                cycle.contains("if (pillsHoldCycle) { return@LaunchedEffect")
        )
        assertTrue(
            "the derived value is a key of the effect, so on a surface that holds it " +
                "re-arms - and on the TV (constant false) focus changes change nothing",
            cycle.contains("pillsHoldCycle") &&
                mobile.contains("LaunchedEffect(\n        pagerState,\n        cycleMs,")
        )
        assertTrue(
            "the TV's press still resolves against the page in front, which is the " +
                "promise that replaces F5's hold",
            mobile.contains("billboardPressPage(") &&
                spotlightCall().contains("onPlay = { page ->")
        )
    }

    @Test
    fun `a TV page change hands focus to the new page's equivalent pill`() {
        assertTrue(
            "the follow is enabled by the flag the TV now passes",
            spotlightCall().contains("holdCycleWhilePillsFocused = false") &&
                mobile.contains("val pillFocusFollowsPage = !holdCycleWhilePillsFocused")
        )
        val effect = mobile.substringAfter("LaunchedEffect(pagerState.currentPage) {")
            .substringBefore("fun stopTrailer()")
        assertTrue(
            "and it lands on the equivalent pill of the page now in front",
            effect.contains("pillFocusFollowsPage && pill != null") &&
                effect.contains("BillboardPill.PLAY -> playPillRequester") &&
                effect.contains("BillboardPill.DETAILS -> detailsPillRequester") &&
                effect.contains("BillboardPill.TRAILER -> trailerPillRequester")
        )
        assertTrue(
            "a page that draws no Trailer pill falls back to Play, which every page has",
            effect.contains("if (!restored && pill != BillboardPill.PLAY) landFocusOn(playPillRequester)")
        )
    }

    // ── F3: every other hold stays ────────────────────────────────────────

    @Test
    fun `the other pauses are unchanged`() {
        val cycle = cycleEffect()
        listOf(
            "if (backgrounded || playbackPageKey != null || playback != null)",
            "if (autoTrailerArmed) return@LaunchedEffect",
            "if (trailerSuppressed) return@LaunchedEffect"
        ).forEach { rung ->
            assertTrue("the cycle still pauses on $rung", cycle.contains(rung))
        }
        // 2026-11-25: the sweep gained a focus input of its own, gated to the
        // D-pad surface. That is not this hold coming back through the side door:
        // the timer still reads `pillsHoldCycle`, and none of the sweep's inputs
        // is a key of this effect, so a rail walk holds the still without
        // re-arming or freezing the page cycle.
        val sweep = mobile.substringAfter("val sweepPaused = reducedMotion ||")
            .substringBefore("// The page this Animatable belongs to")
        assertTrue(
            "the sweep's focus input is the D-pad surface's, through its own gate",
            mobile.contains("val sweepHoldsForFocus = onPillUpPressed != null && !pillsFocused") &&
                sweep.contains("sweepHoldsForFocus")
        )
        assertFalse(
            "and the cycle's hold stays its own: it reads none of the sweep's inputs",
            cycle.contains("sweepHoldsForFocus") ||
                cycle.contains("billboardOnScreen") ||
                sweep.contains("pillsHoldCycle")
        )
    }

    // ── F4: manual navigation still re-arms ───────────────────────────────

    @Test
    fun `the timer re-arms from the page that becomes current`() {
        val cycle = cycleEffect()
        assertTrue(
            "the delay starts from the settled page",
            // Spec audit 2026-11-18, Home L4: the page's settle flag is now part
            // of the pair, so a resolve restarts the dwell.
            cycle.contains("val page = pagerState.settledPage") &&
                cycle.contains("pagerState.isScrollInProgress,")
        )
        assertTrue(
            "and a page change cancels and re-arms it",
            cycle.contains("delay(cycleMs)") &&
                cycle.contains("pagerState.animateScrollToPage(next)")
        )
        assertTrue(
            "the effect is keyed on the pager, so a swipe or a segment press re-arms too",
            mobile.contains("LaunchedEffect(\n        pagerState,\n        cycleMs,")
        )
    }

    // ── helpers ───────────────────────────────────────────────────────────

    private fun source(relative: String): String {
        val file = File(findSourceRoot(), relative)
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
        throw AssertionError("main source root not found from " + System.getProperty("user.dir"))
    }
}
