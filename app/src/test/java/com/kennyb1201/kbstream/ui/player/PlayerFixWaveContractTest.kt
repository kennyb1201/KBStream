package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The 2026-12-02 19:26 field report, pinned where each fault lives.
 *
 * Three separate things, one paste:
 *
 *  - `display claim stale … pacing=not-follows`, released every 43.61 ms over
 *    550 frames at a 23.98 Hz mode, after an automatic source switch rebuilt
 *    the player: a new Surface carries no frame-rate claim, and the matcher
 *    refuses to re-claim on principle (the 2026-10-18 write). It needed one
 *    narrow case allowed - a surface this session never claimed.
 *  - `playback.resolve=26656ms` on a press whose add-on work was 10.8 s: the
 *    auto-play grace was re-armed per ANSWER, so every add-on bought a fresh
 *    window.
 *  - `launchGap=3642ms` with `appCreate=594ms`: one number for two different
 *    halves of the launch, so neither could be convicted.
 */
class PlayerFixWaveContractTest {

    private val matchSource by lazy { read("ui/player/FrameRateMatch.kt") }
    private val native by lazy { read("ui/player/NativePlayerActivity.kt") }
    private val viewModel by lazy { read("ui/streams/StreamsViewModel.kt") }
    private val activity by lazy { read("MainActivity.kt") }

    // ── the surface claim a rebuild loses ─────────────────────────────────

    @Test
    fun `a rebuild can re-claim the surface rate, and only on a surface it has not claimed`() {
        val reclaim = matchSource.substringAfter("fun reclaimSurfaceRate(")
            .substringBefore("private fun requestMode(")

        assertTrue(
            "nothing is claimed before this session has claimed once: a panel moved by " +
                "the MODE request must not take a rate on its live surface",
            reclaim.contains("if (surfaceRateSurface == null) return false")
        )
        assertTrue(
            "a stopped picture is not a reason to write, and no rate is not a rate",
            reclaim.contains("if (contentFps <= 0.0 || released) return false")
        )
        assertTrue(
            "the ask is the existing one, so askSurface's idempotence guard still refuses " +
                "the same surface at the same rate (the 2026-10-22 stutter)",
            reclaim.contains("return askSurfaceIfPossible(contentFps, modeId)")
        )
        assertEquals(
            "and the app reaches it from ONE place - the first-frame hook - so no other path " +
                "can start writing a rate on a live surface (the 2026-10-18 conviction)",
            1,
            Regex("reclaimSurfaceRate\\(").findAll(native).count()
        )
    }

    @Test
    fun `the player re-claims at the first frame, before the latch closes`() {
        val callback = native.substringAfter("override fun onRenderedFirstFrame() {")
            .substringBefore("override fun onVideoSizeChanged(")

        assertTrue(
            "the first frame is when the rebuilt player's surface exists and the picture is up",
            callback.contains("lastContentFps?.let { fps -> frameRateMatcher?.reclaimSurfaceRate(fps) }")
        )
        assertTrue(
            "and it runs before the once-per-load latch, or a rebuild that already latched " +
                "would never reach it",
            callback.indexOf("reclaimSurfaceRate(fps)") <
                callback.indexOf("markFirstFrameRendered()")
        )
    }

    // ── the grace that multiplied per answer ──────────────────────────────

    @Test
    fun `one auto-play window per press, opened by the first strong hand`() {
        val loop = viewModel.substringAfter("while (collected.size < streamAddons.size) {")
            .substringBefore("if (next == null) {")

        assertTrue(
            "the stamp is written once and only while unset",
            loop.contains("if (strongNow && graceOpenedAtMs == 0L)") &&
                loop.contains("graceOpenedAtMs = SystemClock.elapsedRealtime()")
        )
        assertTrue(
            "every wait sees the remainder of that one window",
            // Spec 2026-12-11, F1: the remainder is read through the debrid
            // extension rule (which returns the setting's own close time when
            // no debrid add-on is outstanding), so the one window is still one.
            loop.contains("AutoplayDebridWait.graceCloseAtMs(") &&
                loop.contains("graceOpenedAtMs = graceOpenedAtMs")
        )
        assertTrue(
            "and a spent window ends the collection as a limit, not as a straggler",
            // `leftMs` since 2026-12-10 (F6): the shortest of the viewer's own
            // window and the fast good-enough one is what the press spends.
            loop.contains("leftMs != null && leftMs <= 0L -> null")
        )
        assertFalse(
            "the per-wait grace - the shape that spent six windows on six answers - is gone",
            loop.contains("val graceMs =") || loop.contains("withTimeoutOrNull(graceMs)")
        )
    }

    // ── the launch gap, split ─────────────────────────────────────────────

    @Test
    fun `the launch gap is split at the top of onCreate`() {
        assertTrue(
            "one number for the platform's launch and this method's own top is not an " +
                "attribution: the entry stamp comes first",
            activity.contains("recordLaunch(\"startup.activityEntry\", gap)")
        )
        assertTrue(
            "stamped before anything of ours runs, so the remainder is ours alone",
            activity.indexOf("recordLaunch(\"startup.activityEntry\", gap)") <
                activity.indexOf("setTheme(R.style.Theme_KBStream)")
        )
        assertTrue(
            "and it is recordLaunch, not record: this method runs on every create, and the " +
                "figure is elapsed process time",
            !activity.contains(".record(\"startup.activityEntry\"")
        )
    }

    // ── helpers ───────────────────────────────────────────────────────────

    private fun read(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(
                    dir,
                    "${prefix}src/main/java/com/kennyb1201/kbstream/$relative"
                )
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source not found: $relative")
    }
}
