package com.kennyb1201.kbstream.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The splash choreography as a pure timeline: each Constellation beat owns its
 * window, a linear clock never jumps a stage, the settled hold lasts at least
 * 400ms, and the hold motion starts only after the reveal ends.
 */
class LaunchSplashTimelineTest {

    private val eps = 0.0005f

    @Test
    fun `cold stage windows match the constellation table in order`() {
        assertEquals(2_500L, SplashTimeline.COLD_REVEAL_MS)
        assertEquals(250L, SplashTimeline.COLD_HANDOFF_END_MS)
        assertEquals(200L, SplashTimeline.COLD_CONVERGE_START_MS)
        assertEquals(1_050L, SplashTimeline.COLD_CONVERGE_END_MS)
        assertEquals(950L, SplashTimeline.COLD_RING_START_MS)
        assertEquals(1_350L, SplashTimeline.COLD_RING_END_MS)
        assertEquals(SplashTimeline.COLD_RING_START_MS, SplashTimeline.COLD_MARK_START_MS)
        assertEquals(SplashTimeline.COLD_RING_END_MS, SplashTimeline.COLD_MARK_END_MS)
        assertEquals(1_200L, SplashTimeline.COLD_LETTER_START_MS)
        assertEquals(1_850L, SplashTimeline.COLD_LETTER_END_MS)
        assertEquals(55L, SplashTimeline.COLD_LETTER_STAGGER_MS)
        assertEquals(420L, SplashTimeline.COLD_LETTER_DURATION_MS)
        assertEquals(1_800L, SplashTimeline.COLD_DISSOLVE_START_MS)
        assertEquals(2_150L, SplashTimeline.COLD_DISSOLVE_END_MS)
        assertEquals(2_100L, SplashTimeline.COLD_HOLD_START_MS)
        assertEquals(2_200L, SplashTimeline.COLD_SHEEN_START_MS)
        assertEquals(2_500L, SplashTimeline.COLD_SHEEN_END_MS)
        assertEquals(2_050L, SplashTimeline.COLD_CAPSULE_START_MS)
        assertEquals(SplashTimeline.COLD_REVEAL_MS, SplashTimeline.COLD_SHEEN_END_MS)
        assertEquals(SplashTimeline.COLD_REVEAL_MS, SplashTimeline.COLD_CAPSULE_END_MS)
        assertTrue(
            "the beats run handoff, points, merge, letters, dissolve, hold",
            SplashTimeline.COLD_POINTS_START_MS >= SplashTimeline.COLD_HANDOFF_END_MS - 50L &&
                SplashTimeline.COLD_RING_START_MS > SplashTimeline.COLD_CONVERGE_START_MS &&
                SplashTimeline.COLD_LETTER_START_MS > SplashTimeline.COLD_RING_START_MS &&
                SplashTimeline.COLD_DISSOLVE_START_MS > SplashTimeline.COLD_LETTER_START_MS &&
                SplashTimeline.COLD_HOLD_START_MS >= SplashTimeline.COLD_DISSOLVE_END_MS - 50L
        )
        assertTrue(
            "letters finish by 1,850ms cold",
            SplashTimeline.COLD_LETTER_END_MS <= 1_850L
        )
        assertTrue(
            "capsule can only start from 2,050ms cold",
            SplashTimeline.COLD_CAPSULE_START_MS >= 2_050L
        )
        assertEquals(
            "the settled hold is >= 400ms before the floor",
            400L,
            SplashTimeline.COLD_REVEAL_MS - SplashTimeline.COLD_HOLD_START_MS
        )
        assertTrue(
            "the cold floor clears the reveal by a short settled hold",
            LAUNCH_SPLASH_COLD_FLOOR_MS == 2_650L &&
                LAUNCH_SPLASH_COLD_FLOOR_MS > SplashTimeline.COLD_REVEAL_MS
        )
    }

    @Test
    fun `warm reveal is compressed with the specified windows and 14 points`() {
        assertEquals(1_250L, SplashTimeline.WARM_REVEAL_MS)
        assertEquals(120L, SplashTimeline.WARM_HANDOFF_END_MS)
        assertEquals(100L, SplashTimeline.WARM_CONVERGE_START_MS)
        assertEquals(560L, SplashTimeline.WARM_CONVERGE_END_MS)
        assertEquals(500L, SplashTimeline.WARM_RING_START_MS)
        assertEquals(720L, SplashTimeline.WARM_RING_END_MS)
        assertEquals(640L, SplashTimeline.WARM_LETTER_START_MS)
        assertEquals(980L, SplashTimeline.WARM_LETTER_END_MS)
        assertEquals(950L, SplashTimeline.WARM_DISSOLVE_START_MS)
        assertEquals(1_120L, SplashTimeline.WARM_DISSOLVE_END_MS)
        assertEquals(1_100L, SplashTimeline.WARM_HOLD_START_MS)
        assertEquals(1_100L, SplashTimeline.WARM_SHEEN_START_MS)
        assertEquals(1_250L, SplashTimeline.WARM_SHEEN_END_MS)
        assertEquals(1_050L, SplashTimeline.WARM_CAPSULE_START_MS)
        assertEquals(SplashTimeline.WARM_REVEAL_MS, SplashTimeline.WARM_SHEEN_END_MS)
        assertEquals(SplashTimeline.WARM_REVEAL_MS, SplashTimeline.WARM_CAPSULE_END_MS)
        assertEquals(24, splashPointTable(LaunchSplashMode.ANIMATED_COLD).size)
        assertEquals(14, splashPointTable(LaunchSplashMode.ANIMATED_WARM).size)
        assertTrue(
            "warm floor covers the compressed reveal, cap stays above both floors",
            LAUNCH_SPLASH_WARM_FLOOR_MS == 1_350L &&
                LAUNCH_SPLASH_WARM_FLOOR_MS > SplashTimeline.WARM_REVEAL_MS &&
                LAUNCH_SPLASH_COLD_FLOOR_MS < LAUNCH_SPLASH_HOME_CAP_MS &&
                LAUNCH_SPLASH_HOME_CAP_MS == 3_400L
        )
    }

    @Test
    fun `the clock is linear elapsed milliseconds not one globally eased fraction`() {
        assertEquals(0L, SplashTimeline.elapsedMs(0f, LaunchSplashMode.ANIMATED_COLD))
        assertEquals(1_250L, SplashTimeline.elapsedMs(0.5f, LaunchSplashMode.ANIMATED_COLD))
        assertEquals(2_500L, SplashTimeline.elapsedMs(1f, LaunchSplashMode.ANIMATED_COLD))
        assertEquals(625L, SplashTimeline.elapsedMs(0.5f, LaunchSplashMode.ANIMATED_WARM))
        assertEquals(1_250L, SplashTimeline.elapsedMs(1f, LaunchSplashMode.ANIMATED_WARM))
        assertEquals(0L, SplashTimeline.elapsedMs(1f, LaunchSplashMode.STATIC_PROFILE))
    }

    @Test
    fun `whole mark resolves from handoff scale through overshoot to settled`() {
        val mode = LaunchSplashMode.ANIMATED_COLD
        assertEquals(0.64f, SplashTimeline.markScale(0L, mode), eps)
        assertEquals(0.64f, SplashTimeline.markScale(950L, mode), eps)
        assertEquals(1.03f, SplashTimeline.markScale(1_238L, mode), eps)
        assertEquals(1f, SplashTimeline.markScale(1_350L, mode), eps)
        assertEquals(1f, SplashTimeline.markScale(2_500L, mode), eps)
        assertTrue(
            "mark alpha is present at handoff and resolves to full by merge end",
            SplashTimeline.markAlpha(0L, mode) < 1f &&
                SplashTimeline.markAlpha(950L, mode) < SplashTimeline.markAlpha(1_350L, mode) &&
                SplashTimeline.markAlpha(1_350L, mode) == 1f
        )
        assertEquals(1f, SplashTimeline.markScale(1_000L, LaunchSplashMode.STATIC_PROFILE), eps)
        assertEquals(1f, SplashTimeline.markAlpha(0L, LaunchSplashMode.STATIC_PROFILE), eps)
    }

    @Test
    fun `phone lockup fit keeps the handoff ring at the system frame's bounds`() {
        val mode = LaunchSplashMode.ANIMATED_COLD
        val phoneFit = 0.70f
        assertEquals(
            "handoff ring is absolute 0.64 regardless of phone lockup fit",
            0.64f,
            SplashTimeline.markScale(0L, mode, phoneFit),
            eps
        )
        assertEquals(
            "overshoot is 1.03 of the fitted settled mark",
            1.03f * phoneFit,
            SplashTimeline.markScale(1_238L, mode, phoneFit),
            eps
        )
        assertEquals(
            "settled mark uses the same fit as the wordmark",
            phoneFit,
            SplashTimeline.markScale(1_350L, mode, phoneFit),
            eps
        )
        assertTrue(
            "a very narrow fit still never shrinks below the handoff at the peak",
            SplashTimeline.markScale(1_238L, mode, 0.50f) >= 0.64f
        )
    }

    @Test
    fun `warm mark resolve is the same shape in the compressed merge window`() {
        val mode = LaunchSplashMode.ANIMATED_WARM
        assertEquals(0.64f, SplashTimeline.markScale(0L, mode), eps)
        assertEquals(0.64f, SplashTimeline.markScale(500L, mode), eps)
        assertTrue(SplashTimeline.markScale(658L, mode) > 1.029f)
        assertEquals(1f, SplashTimeline.markScale(720L, mode), eps)
        assertEquals(1f, SplashTimeline.markScale(1_250L, mode), eps)
    }

    @Test
    fun `letters stagger across their window and all land by its end`() {
        val mode = LaunchSplashMode.ANIMATED_COLD
        assertEquals(0f, SplashTimeline.wordLetterProgress(1_200L, 0, 8, mode), eps)
        assertTrue(
            "the first letter starts rising before the last",
            SplashTimeline.wordLetterProgress(1_255L, 0, 8, mode) > 0f &&
                SplashTimeline.wordLetterProgress(1_255L, 7, 8, mode) == 0f
        )
        assertTrue(
            "letters are still moving mid-window",
            SplashTimeline.wordLetterProgress(1_500L, 3, 8, mode) in 0.01f..0.99f
        )
        for (index in 0 until 8) {
            assertEquals(
                "letter $index has landed by 1,850ms",
                1f,
                SplashTimeline.wordLetterProgress(1_850L, index, 8, mode),
                eps
            )
        }
        assertEquals(0f, SplashTimeline.wordSettleFraction(1_200L, mode), eps)
        assertTrue(
            "tracking settles progressively, not in one step",
            SplashTimeline.wordSettleFraction(1_500L, mode) in 0.01f..0.99f
        )
        assertEquals(1f, SplashTimeline.wordSettleFraction(1_850L, mode), eps)
    }

    @Test
    fun `warm letters finish before the compressed reveal ends`() {
        val mode = LaunchSplashMode.ANIMATED_WARM
        assertTrue(SplashTimeline.wordLetterProgress(660L, 0, 8, mode) > 0f)
        assertEquals(0f, SplashTimeline.wordLetterProgress(660L, 7, 8, mode), eps)
        for (index in 0 until 8) {
            assertEquals(
                1f,
                SplashTimeline.wordLetterProgress(980L, index, 8, mode),
                eps
            )
        }
        assertEquals(1f, SplashTimeline.wordSettleFraction(980L, mode), eps)
    }

    @Test
    fun `sheen crosses once and capsule waits until the reveal's last beat`() {
        val cold = LaunchSplashMode.ANIMATED_COLD
        assertEquals(0f, SplashTimeline.sheenFraction(2_199L, cold), eps)
        assertTrue(SplashTimeline.sheenFraction(2_350L, cold) in 0.01f..0.99f)
        assertEquals(1f, SplashTimeline.sheenFraction(2_500L, cold), eps)
        assertEquals(0f, SplashTimeline.capsuleFraction(2_049L, cold), eps)
        assertTrue(SplashTimeline.capsuleFraction(2_200L, cold) > 0f)
        assertEquals(1f, SplashTimeline.capsuleFraction(2_500L, cold), eps)
        assertTrue(
            "capsule is absent during every early beat",
            SplashTimeline.capsuleFraction(300L, cold) == 0f &&
                SplashTimeline.capsuleFraction(1_800L, cold) == 0f
        )

        val warm = LaunchSplashMode.ANIMATED_WARM
        assertEquals(0f, SplashTimeline.sheenFraction(1_099L, warm), eps)
        assertTrue(SplashTimeline.sheenFraction(1_175L, warm) in 0.01f..0.99f)
        assertEquals(1f, SplashTimeline.sheenFraction(1_250L, warm), eps)
        assertEquals(0f, SplashTimeline.capsuleFraction(1_049L, warm), eps)
        assertTrue(SplashTimeline.capsuleFraction(1_100L, warm) > 0f)
        assertEquals(1f, SplashTimeline.capsuleFraction(1_250L, warm), eps)
    }

    @Test
    fun `glow fades in at handoff, blooms once through merge, then decays`() {
        val cold = LaunchSplashMode.ANIMATED_COLD
        assertEquals(0f, SplashTimeline.glowAlpha(0L, cold), eps)
        assertEquals(0.10f, SplashTimeline.glowAlpha(250L, cold), eps)
        assertTrue("handoff glow peak stays <= 0.12", SplashTimeline.glowAlpha(250L, cold) <= 0.12f)
        assertTrue(
            "the one bloom peaks above the base glow",
            SplashTimeline.glowAlpha(1_090L, cold) > SplashTimeline.glowAlpha(250L, cold)
        )
        val coldPeak = SplashTimeline.glowAlpha(1_090L, cold)
        assertTrue("bloom peak stays <= 0.18", coldPeak in 0.15f..0.18f)
        assertTrue(
            "bloom decays back to base by the merge end",
            SplashTimeline.glowAlpha(1_350L, cold) < coldPeak &&
                SplashTimeline.glowAlpha(1_350L, cold) == 0.10f
        )
        assertEquals(0.10f, SplashTimeline.glowAlpha(2_500L, cold), eps)

        val warm = LaunchSplashMode.ANIMATED_WARM
        assertEquals(0f, SplashTimeline.glowAlpha(0L, warm), eps)
        assertEquals(0.10f, SplashTimeline.glowAlpha(120L, warm), eps)
        val warmPeak = SplashTimeline.glowAlpha(577L, warm)
        assertTrue(warmPeak in 0.15f..0.18f)
        assertTrue(SplashTimeline.glowAlpha(720L, warm) < warmPeak)
    }

    @Test
    fun `ring fades in over merge, holds, and is fully gone by the dissolve end`() {
        val cold = LaunchSplashMode.ANIMATED_COLD
        assertEquals(0f, SplashTimeline.ringAlpha(949L, cold), eps)
        assertTrue(SplashTimeline.ringAlpha(1_150L, cold) in 0.01f..0.84f)
        assertEquals(0.85f, SplashTimeline.ringAlpha(1_350L, cold), eps)
        assertEquals(0.85f, SplashTimeline.ringAlpha(1_800L, cold), eps)
        assertTrue(SplashTimeline.ringAlpha(2_000L, cold) in 0.01f..0.84f)
        assertEquals(0f, SplashTimeline.ringAlpha(2_150L, cold), eps)
        assertEquals(0f, SplashTimeline.ringAlpha(2_500L, cold), eps)

        val warm = LaunchSplashMode.ANIMATED_WARM
        assertEquals(0f, SplashTimeline.ringAlpha(499L, warm), eps)
        assertEquals(0.85f, SplashTimeline.ringAlpha(720L, warm), eps)
        assertEquals(0.85f, SplashTimeline.ringAlpha(950L, warm), eps)
        assertEquals(0f, SplashTimeline.ringAlpha(1_120L, warm), eps)
    }

    @Test
    fun `point alpha fades in, holds, and fades out with merge`() {
        val mode = LaunchSplashMode.ANIMATED_COLD
        val spec = splashPointTable(mode).first { it.delayFraction == 0f }
        val start = SplashTimeline.pointStartMs(spec.delayFraction, mode)
        assertEquals(200L, start)
        assertEquals(0f, SplashTimeline.pointAlpha(spec.delayFraction, spec.alphaCap, mode, start), eps)
        assertTrue(
            SplashTimeline.pointAlpha(
                spec.delayFraction,
                spec.alphaCap,
                mode,
                start + 75L
            ) in 0.01f..(spec.alphaCap - 0.01f)
        )
        assertEquals(
            spec.alphaCap,
            SplashTimeline.pointAlpha(spec.delayFraction, spec.alphaCap, mode, start + 150L),
            eps
        )
        assertEquals(
            "alpha stays constant during convergence",
            spec.alphaCap,
            SplashTimeline.pointAlpha(spec.delayFraction, spec.alphaCap, mode, 900L),
            eps
        )
        assertTrue(
            SplashTimeline.pointAlpha(spec.delayFraction, spec.alphaCap, mode, 1_150L) in
                0.01f..(spec.alphaCap - 0.01f)
        )
        assertEquals(
            "alpha is zero at merge end",
            0f,
            SplashTimeline.pointAlpha(spec.delayFraction, spec.alphaCap, mode, 1_350L),
            eps
        )
    }

    @Test
    fun `hold motion starts only after the reveal ends`() {
        assertTrue(SPLASH_PULSE_HALF_PERIOD_MS * 2 == 1_600)
        assertEquals(0.88f, SPLASH_PULSE_MIN_ALPHA, eps)
        assertTrue(SPLASH_SHIMMER_PERIOD_MS > 0)
        assertTrue(SplashTimeline.COLD_REVEAL_MS < LAUNCH_SPLASH_COLD_FLOOR_MS)
        assertTrue(SplashTimeline.WARM_REVEAL_MS < LAUNCH_SPLASH_WARM_FLOOR_MS)
        assertEquals(
            "cold reveals end at 2,500ms before the floor",
            2_500L,
            SplashTimeline.COLD_REVEAL_MS
        )
        assertEquals(
            "hold still reports after the floor and up to the Home cap",
            "hold",
            SplashTimeline.stageAt(
                LaunchSplashMode.ANIMATED_COLD,
                LAUNCH_SPLASH_HOME_CAP_MS,
                reducedMotion = false
            )
        )
        assertEquals(
            "hold",
            SplashTimeline.stageAt(
                LaunchSplashMode.ANIMATED_WARM,
                LAUNCH_SPLASH_WARM_FLOOR_MS,
                reducedMotion = false
            )
        )
    }

    @Test
    fun `diagnostics stage names the new beats`() {
        assertEquals(
            "points",
            launchSplashRevealStage(
                LaunchSplashMode.ANIMATED_COLD,
                elapsedMs = 100L,
                reducedMotion = false
            )
        )
        assertEquals(
            "ring",
            launchSplashRevealStage(
                LaunchSplashMode.ANIMATED_COLD,
                elapsedMs = 1_000L,
                reducedMotion = false
            )
        )
        assertEquals(
            "letters",
            launchSplashRevealStage(
                LaunchSplashMode.ANIMATED_COLD,
                elapsedMs = 1_300L,
                reducedMotion = false
            )
        )
        assertEquals(
            "dissolve",
            launchSplashRevealStage(
                LaunchSplashMode.ANIMATED_COLD,
                elapsedMs = 1_900L,
                reducedMotion = false
            )
        )
        assertEquals(
            "hold",
            launchSplashRevealStage(
                LaunchSplashMode.ANIMATED_COLD,
                elapsedMs = 2_200L,
                reducedMotion = false
            )
        )
        assertEquals(
            "hold",
            launchSplashRevealStage(
                LaunchSplashMode.ANIMATED_COLD,
                elapsedMs = 2_650L,
                reducedMotion = false
            )
        )

        assertEquals(
            "points",
            launchSplashRevealStage(
                LaunchSplashMode.ANIMATED_WARM,
                elapsedMs = 50L,
                reducedMotion = false
            )
        )
        assertEquals(
            "ring",
            launchSplashRevealStage(
                LaunchSplashMode.ANIMATED_WARM,
                elapsedMs = 550L,
                reducedMotion = false
            )
        )
        assertEquals(
            "letters",
            launchSplashRevealStage(
                LaunchSplashMode.ANIMATED_WARM,
                elapsedMs = 700L,
                reducedMotion = false
            )
        )
        assertEquals(
            "dissolve",
            launchSplashRevealStage(
                LaunchSplashMode.ANIMATED_WARM,
                elapsedMs = 1_000L,
                reducedMotion = false
            )
        )
        assertEquals(
            "hold",
            launchSplashRevealStage(
                LaunchSplashMode.ANIMATED_WARM,
                elapsedMs = 1_100L,
                reducedMotion = false
            )
        )
        assertEquals(
            "hold",
            launchSplashRevealStage(
                LaunchSplashMode.ANIMATED_WARM,
                elapsedMs = 1_350L,
                reducedMotion = false
            )
        )

        listOf("points", "ring", "letters", "dissolve", "hold").forEach { stage ->
            assertFalse(stage == "streaks" || stage == "sheen" || stage == "mark")
        }
        assertEquals(
            "profile and reduced motion never claim an animated stage",
            "settled",
            launchSplashRevealStage(
                LaunchSplashMode.STATIC_PROFILE,
                elapsedMs = 0L,
                reducedMotion = false
            )
        )
        assertEquals(
            "settled",
            launchSplashRevealStage(
                LaunchSplashMode.ANIMATED_COLD,
                elapsedMs = 500L,
                reducedMotion = true
            )
        )
    }

    @Test
    fun `draw budget stays inside the constellation envelope`() {
        assertTrue(SPLASH_COLD_POINT_COUNT in 1..24)
        assertEquals(24, SPLASH_COLD_POINT_COUNT)
        assertEquals(14, SPLASH_WARM_POINT_COUNT)
        assertEquals(8, (0 until SPLASH_COLD_POINT_COUNT).count(::isSplashDissolvePoint))
        assertTrue(SPLASH_CAPSULE_MAX_ALPHA in 0.01f..1f)
        assertTrue(SPLASH_RING_PEAK_ALPHA <= 0.85f)
        assertTrue(SPLASH_POINT_HALO_ALPHA <= 0.25f)
        assertTrue(SPLASH_POINT_TRAIL_ALPHA_FACTOR <= 0.35f)
        assertTrue(SPLASH_POINT_BOW_DP <= 6f)
    }
}
