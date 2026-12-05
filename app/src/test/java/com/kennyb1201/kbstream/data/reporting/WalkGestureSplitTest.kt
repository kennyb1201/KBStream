package com.kennyb1201.kbstream.data.reporting

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The walk split by gesture: a hold or a step (2026-12-04).
 *
 * The 0.9.653 walk closed the question the card measure was asked: `p50=16ms`
 * (the median frame fits the budget) after `p50=33ms`, with `uiAnim` halved. What
 * it left is a tail - `p95=83ms`, `>33=111` of 456 - and two candidate owners
 * with different fixes: the tile composed as it glides in, or the focus animation
 * on the card a step just moved to. The line could not say which, so the next
 * build files every frame under the gesture that drew it and prints both halves.
 *
 * The summariser and the line are pure, so what a paste will carry is pinned
 * here; the wiring that feeds it is pinned by source, because the tag has to be
 * published from the screen's own glide state or every frame reads as a step.
 */
class WalkGestureSplitTest {

    private fun frames(frames: Int, p50: Int, p95: Int, over33: Int) =
        FrameStats(
            frames = frames,
            p50Ms = p50,
            p95Ms = p95,
            maxMs = 150,
            over16Ms = frames / 2,
            over33Ms = over33
        )

    @Test
    fun `each half carries its own percentiles and its own composition cost`() {
        val line = FrameHistogram.gestureSplit(
            glide = frames(frames = 86, p50 = 16, p95 = 33, over33 = 6),
            step = frames(frames = 370, p50 = 16, p95 = 100, over33 = 99),
            glideAnim = FrameStats(86, 7, 20, 40, 20, 1),
            stepAnim = FrameStats(370, 8, 41, 90, 210, 60)
        )

        assertEquals(
            " two halves, two answers: the glide half fits the budget and the " +
                "step half owns the tail, so the fix is the focus animation",
            " walkSplit glide(frames=86 p50=16ms p95=33ms >33=6 animP50=7ms)" +
                " step(frames=370 p50=16ms p95=100ms >33=99 animP50=8ms)",
            line
        )
    }

    @Test
    fun `a half that never ran says so instead of disappearing`() {
        val line = FrameHistogram.gestureSplit(
            glide = null,
            step = frames(frames = 40, p50 = 16, p95 = 50, over33 = 4),
            glideAnim = null,
            stepAnim = null,
            glideOns = 0
        )

        assertEquals(
            " a walk of taps is all steps - printing only the step half would " +
                "read as a split that found one population rather than as a " +
                "gesture that never happened, and `ons=0` says no hold was taken",
            " walkSplit glide(none ons=0) step(frames=40 p50=16ms p95=50ms >33=4)",
            line
        )
    }

    @Test
    fun `a hold that ran but filed nothing is told apart from no hold at all`() {
        // The 0.9.654 field walk printed `glide(none)` with no way to tell which
        // of the two it was. `ons` is the difference: holds that started and left
        // no frames mean the filing is broken, which is a probe bug to fix here
        // rather than a walk the viewer did wrong.
        val neverHeld = FrameHistogram.gestureSplit(
            glide = null,
            step = frames(frames = 40, p50 = 16, p95 = 50, over33 = 4),
            glideAnim = null,
            stepAnim = null,
            glideOns = 0
        )
        val heldAndLost = FrameHistogram.gestureSplit(
            glide = null,
            step = frames(frames = 40, p50 = 16, p95 = 50, over33 = 4),
            glideAnim = null,
            stepAnim = null,
            glideOns = 2
        )

        assertTrue("no hold reads ons=0", neverHeld.contains("glide(none ons=0)"))
        assertTrue("a lost hold reads ons=2", heldAndLost.contains("glide(none ons=2)"))
    }

    @Test
    fun `a split that can answer nothing stays silent`() {
        assertEquals(
            "no frames on either side is no segment, the same rule the other " +
                "splits follow",
            "",
            FrameHistogram.gestureSplit(null, null, null, null)
        )
    }

    // ── wiring: the tag has to come from the screen's own glide state ────

    private val sourceRoot: File by lazy {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return@lazy candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found from " + System.getProperty("user.dir"))
    }

    private fun source(relative: String): String {
        val file = File(sourceRoot, relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    @Test
    fun `Home publishes its glide flag and the trace files frames by it`() {
        val home = source("com/kennyb1201/kbstream/ui/home/HomeScreen.kt")
        assertTrue(
            "Home must publish the flag it gives its cards, or every frame of a " +
                "hold is filed as a step and the split answers nothing",
            home.contains("UiFrameTrace.noteGlideActive(glideActive.value)")
        )
        assertTrue(
            "and it must clear it when the screen goes away: a flag left true " +
                "would file another surface's walk as a glide",
            home.contains("onDispose { UiFrameTrace.noteGlideActive(false) }")
        )

        val trace = source("com/kennyb1201/kbstream/data/reporting/UiFrameTrace.kt")
        assertTrue(
            "the deltas and the anim readings must both be filed by the flag",
            trace.contains("session.glideDeltas[session.glideCount++] = deltaMs") &&
                trace.contains("session.stepDeltas[session.stepCount++] = deltaMs") &&
                trace.contains("session.glideAnim[session.glideAnimCount++] = animMsAtLeastZero") &&
                trace.contains("session.stepAnim[session.stepAnimCount++] = animMsAtLeastZero")
        )
        assertTrue(
            "and the line must carry the split, or the filing is never read",
            trace.contains("FrameHistogram.gestureSplit(")
        )
    }

    @Test
    fun `a glide opens its own session, because no step opens one in time`() {
        // The 2026-12-04 hold: `glideHook on V[... arm=2 st=5 nf=0]` beside
        // `glide(none ons=0)` and 17 frames. The hook had run five glides; the
        // meter had closed 350 ms after the last step, before the hold armed
        // them, so the glide - the gesture the split exists for - was sampled by
        // nothing. The rising edge now opens the session itself.
        val trace = source("com/kennyb1201/kbstream/data/reporting/UiFrameTrace.kt")
        assertTrue(
            "the glide's rising edge must open a session when no other meter " +
                "is running, or a hold is never sampled at all. Since 2026-12-05 the " +
                "label travels with the edge (Home and the Library both glide), so " +
                "the opening edge stores it and the session is begun under it",
            trace.contains("glideLabel = label") &&
                trace.contains("begin(glideLabel)")
        )
        assertTrue(
            "and the falling edge must close THAT session again, or the next step's " +
                "walk is filed under a glide that ended - or, with a fixed label, a " +
                "Library glide is never closed because its label differs",
            trace.contains("endIf(glideLabel)")
        )
        assertTrue(
            "the label has to be a surface-shaped one, so the paste carries " +
                "`frame: home-glide` beside `frame: home-walk`",
            trace.contains("const val GLIDE_LABEL = \"home-glide\"")
        )
        assertTrue(
            "a glide that starts inside a walk's session must not steal it: " +
                "the `ons` count only means something if the walk keeps its line",
            trace.contains("if (it.glideOns < MAX_FRAMES) it.glideOns++")
        )
    }
}
