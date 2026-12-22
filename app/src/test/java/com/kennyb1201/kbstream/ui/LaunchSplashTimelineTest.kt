package com.kennyb1201.kbstream.ui

import com.kennyb1201.kbstream.ui.components.SPLASH_STREAK_COUNT
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The splash choreography as a pure timeline: each stage owns its window, a
 * linear clock never jumps a stage, the whole mark resolves from the system
 * frame's painted bounds to the picker mark, and the hold motion starts when
 * the reveal ends rather than after the cold floor.
 */
class LaunchSplashTimelineTest {

    private val eps = 0.0005f

    @Test
    fun `cold stage windows match the reveal table in order`() {
        assertEquals(1_500L, SplashTimeline.COLD_REVEAL_MS)
        assertTrue(
            "cold reveal sits inside the 1.4-1.8s band",
            SplashTimeline.COLD_REVEAL_MS in 1_400L..1_800L
        )
        assertEquals(0L, SplashTimeline.COLD_STREAK_START_MS)
        assertEquals(700L, SplashTimeline.COLD_STREAK_END_MS)
        assertEquals(250L, SplashTimeline.COLD_RING_START_MS)
        assertEquals(950L, SplashTimeline.COLD_RING_END_MS)
        assertEquals(300L, SplashTimeline.COLD_MARK_START_MS)
        assertEquals(1_000L, SplashTimeline.COLD_MARK_END_MS)
        assertEquals(550L, SplashTimeline.COLD_LETTER_START_MS)
        assertEquals(1_300L, SplashTimeline.COLD_LETTER_END_MS)
        assertEquals(1_100L, SplashTimeline.COLD_SHEEN_START_MS)
        assertEquals(1_500L, SplashTimeline.COLD_SHEEN_END_MS)
        assertEquals(1_300L, SplashTimeline.COLD_CAPSULE_START_MS)
        assertEquals(SplashTimeline.COLD_REVEAL_MS, SplashTimeline.COLD_SHEEN_END_MS)
        assertEquals(SplashTimeline.COLD_REVEAL_MS, SplashTimeline.COLD_CAPSULE_END_MS)
        assertTrue(
            "ring and mark start after the streaks gather begins",
            SplashTimeline.COLD_RING_START_MS > SplashTimeline.COLD_STREAK_START_MS &&
                SplashTimeline.COLD_MARK_START_MS >= SplashTimeline.COLD_RING_START_MS
        )
        assertTrue(
            "letters overlap the tail of the ring and mark resolve",
            SplashTimeline.COLD_LETTER_START_MS > SplashTimeline.COLD_MARK_START_MS &&
                SplashTimeline.COLD_LETTER_START_MS < SplashTimeline.COLD_MARK_END_MS
        )
        assertTrue(
            "capsule arrives after the letters have resolved",
            SplashTimeline.COLD_CAPSULE_START_MS >= SplashTimeline.COLD_LETTER_END_MS
        )
    }

    @Test
    fun `warm reveal is compressed and its restated floor lets it read`() {
        assertEquals(800L, SplashTimeline.WARM_REVEAL_MS)
        assertTrue(
            "warm reveal sits inside the 700-900ms band",
            SplashTimeline.WARM_REVEAL_MS in 700L..900L
        )
        assertEquals(800L, SplashTimeline.WARM_SHEEN_END_MS)
        assertEquals(2_500L, LAUNCH_SPLASH_HOME_CAP_MS)
        assertTrue(
            "warm floor is restated to cover the compressed reveal, cap unchanged",
            LAUNCH_SPLASH_WARM_FLOOR_MS == 900L &&
                LAUNCH_SPLASH_WARM_FLOOR_MS > SplashTimeline.WARM_REVEAL_MS &&
                LAUNCH_SPLASH_WARM_FLOOR_MS < LAUNCH_SPLASH_HOME_CAP_MS
        )
        assertTrue(
            "cold floor still covers the cold reveal",
            LAUNCH_SPLASH_COLD_FLOOR_MS == 1_600L &&
                LAUNCH_SPLASH_COLD_FLOOR_MS > SplashTimeline.COLD_REVEAL_MS
        )
    }

    @Test
    fun `the clock is linear elapsed milliseconds not one globally eased fraction`() {
        assertEquals(0L, SplashTimeline.elapsedMs(0f, LaunchSplashMode.ANIMATED_COLD))
        assertEquals(750L, SplashTimeline.elapsedMs(0.5f, LaunchSplashMode.ANIMATED_COLD))
        assertEquals(1_500L, SplashTimeline.elapsedMs(1f, LaunchSplashMode.ANIMATED_COLD))
        assertEquals(400L, SplashTimeline.elapsedMs(0.5f, LaunchSplashMode.ANIMATED_WARM))
        assertEquals(800L, SplashTimeline.elapsedMs(1f, LaunchSplashMode.ANIMATED_WARM))
        assertEquals(0L, SplashTimeline.elapsedMs(1f, LaunchSplashMode.STATIC_PROFILE))
    }

    @Test
    fun `whole mark resolves from handoff scale through overshoot to settled`() {
        val mode = LaunchSplashMode.ANIMATED_COLD
        assertEquals(0.64f, SplashTimeline.markScale(0L, mode), eps)
        assertEquals(0.64f, SplashTimeline.markScale(300L, mode), eps)
        assertEquals(1.04f, SplashTimeline.markScale(804L, mode), eps)
        assertEquals(1f, SplashTimeline.markScale(1_000L, mode), eps)
        assertEquals(1f, SplashTimeline.markScale(1_500L, mode), eps)
        assertTrue(
            "mark alpha is present at handoff and resolves to full",
            SplashTimeline.markAlpha(0L, mode) < 1f &&
                SplashTimeline.markAlpha(300L, mode) < SplashTimeline.markAlpha(1_000L, mode) &&
                SplashTimeline.markAlpha(1_000L, mode) == 1f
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
            "overshoot is 1.04 of the fitted settled mark",
            1.04f * phoneFit,
            SplashTimeline.markScale(804L, mode, phoneFit),
            eps
        )
        assertEquals(
            "settled mark uses the same fit as the wordmark",
            phoneFit,
            SplashTimeline.markScale(1_000L, mode, phoneFit),
            eps
        )
        assertTrue(
            "a very narrow fit still never shrinks below the handoff at the peak",
            SplashTimeline.markScale(804L, mode, 0.50f) >= 0.64f
        )
    }

    @Test
    fun `warm mark resolve is the same shape in half the time`() {
        val mode = LaunchSplashMode.ANIMATED_WARM
        assertEquals(0.64f, SplashTimeline.markScale(0L, mode), eps)
        assertEquals(1.04f, SplashTimeline.markScale(360L, mode), eps)
        assertEquals(1f, SplashTimeline.markScale(500L, mode), eps)
        assertEquals(1f, SplashTimeline.markScale(800L, mode), eps)
    }

    @Test
    fun `letters stagger across their window and are settled by its end`() {
        val mode = LaunchSplashMode.ANIMATED_COLD
        assertEquals(
            0f,
            SplashTimeline.wordLetterProgress(550L, 0, 8, mode),
            eps
        )
        assertTrue(
            "the first letter starts rising before the last",
            SplashTimeline.wordLetterProgress(600L, 0, 8, mode) > 0f &&
                SplashTimeline.wordLetterProgress(600L, 7, 8, mode) == 0f
        )
        assertTrue(
            "letters are still moving mid-window",
            SplashTimeline.wordLetterProgress(1_000L, 3, 8, mode) in 0.01f..0.99f
        )
        assertEquals(1f, SplashTimeline.wordLetterProgress(1_300L, 0, 8, mode), eps)
        assertEquals(1f, SplashTimeline.wordLetterProgress(1_300L, 7, 8, mode), eps)
        assertEquals(0f, SplashTimeline.wordSettleFraction(550L, mode), eps)
        assertTrue(
            "tracking settles progressively, not in one step",
            SplashTimeline.wordSettleFraction(900L, mode) in 0.01f..0.99f
        )
        assertEquals(1f, SplashTimeline.wordSettleFraction(1_300L, mode), eps)
    }

    @Test
    fun `warm letters finish before the compressed reveal ends`() {
        val mode = LaunchSplashMode.ANIMATED_WARM
        assertTrue(SplashTimeline.wordLetterProgress(250L, 0, 8, mode) > 0f)
        assertEquals(0f, SplashTimeline.wordLetterProgress(200L, 7, 8, mode), eps)
        assertEquals(1f, SplashTimeline.wordLetterProgress(700L, 7, 8, mode), eps)
        assertEquals(1f, SplashTimeline.wordSettleFraction(700L, mode), eps)
    }

    @Test
    fun `sheen crosses once and capsule waits until the reveal is mostly done`() {
        val cold = LaunchSplashMode.ANIMATED_COLD
        assertEquals(0f, SplashTimeline.sheenFraction(1_099L, cold), eps)
        assertTrue(SplashTimeline.sheenFraction(1_300L, cold) in 0.01f..0.99f)
        assertEquals(1f, SplashTimeline.sheenFraction(1_500L, cold), eps)
        assertEquals(0f, SplashTimeline.capsuleFraction(1_299L, cold), eps)
        assertTrue(SplashTimeline.capsuleFraction(1_400L, cold) > 0f)
        assertEquals(1f, SplashTimeline.capsuleFraction(1_500L, cold), eps)
        assertTrue(
            "capsule is absent during the early reveal",
            SplashTimeline.capsuleFraction(300L, cold) == 0f &&
                SplashTimeline.capsuleFraction(1_000L, cold) == 0f
        )

        val warm = LaunchSplashMode.ANIMATED_WARM
        assertEquals(0f, SplashTimeline.sheenFraction(499L, warm), eps)
        assertTrue(SplashTimeline.sheenFraction(650L, warm) in 0.01f..0.99f)
        assertEquals(1f, SplashTimeline.sheenFraction(800L, warm), eps)
        assertEquals(0f, SplashTimeline.capsuleFraction(799L, warm), eps)
        assertTrue(SplashTimeline.capsuleFraction(900L, warm) > 0f)
        assertEquals(1f, SplashTimeline.capsuleFraction(1_000L, warm), eps)
    }

    @Test
    fun `glow follows the streak gather instead of a global fraction`() {
        val cold = LaunchSplashMode.ANIMATED_COLD
        assertEquals(0f, SplashTimeline.glowFraction(0L, cold), eps)
        assertTrue(SplashTimeline.glowFraction(350L, cold) in 0.01f..0.99f)
        assertEquals(1f, SplashTimeline.glowFraction(700L, cold), eps)
        assertEquals(1f, SplashTimeline.glowFraction(1_500L, cold), eps)
        assertTrue(
            "warm glow follows its shorter mark resolve",
            SplashTimeline.glowFraction(250L, LaunchSplashMode.ANIMATED_WARM) in 0.01f..0.99f &&
                SplashTimeline.glowFraction(500L, LaunchSplashMode.ANIMATED_WARM) == 1f
        )
    }

    @Test
    fun `hold motion continues past the reveal and is not gated behind the floor`() {
        assertTrue(SPLASH_PULSE_HALF_PERIOD_MS * 2 == 1_600)
        assertEquals(0.88f, SPLASH_PULSE_MIN_ALPHA, eps)
        assertTrue(SPLASH_SHIMMER_PERIOD_MS > 0)
        assertTrue(
            "cold hold starts at reveal end (1500ms), before the 1600ms floor",
            SplashTimeline.COLD_REVEAL_MS < LAUNCH_SPLASH_COLD_FLOOR_MS
        )
        assertEquals(
            "hold",
            SplashTimeline.stageAt(
                LaunchSplashMode.ANIMATED_COLD,
                SplashTimeline.COLD_REVEAL_MS,
                reducedMotion = false
            )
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
    fun `diagnostics stage names the reveal point reached at dismissal`() {
        assertEquals(
            "streaks",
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
                elapsedMs = 400L,
                reducedMotion = false
            )
        )
        assertEquals(
            "letters",
            launchSplashRevealStage(
                LaunchSplashMode.ANIMATED_COLD,
                elapsedMs = 800L,
                reducedMotion = false
            )
        )
        assertEquals(
            "sheen",
            launchSplashRevealStage(
                LaunchSplashMode.ANIMATED_COLD,
                elapsedMs = 1_200L,
                reducedMotion = false
            )
        )
        assertEquals(
            "hold",
            launchSplashRevealStage(
                LaunchSplashMode.ANIMATED_COLD,
                elapsedMs = 1_600L,
                reducedMotion = false
            )
        )
        assertEquals(
            "mark",
            launchSplashRevealStage(
                LaunchSplashMode.ANIMATED_WARM,
                elapsedMs = 100L,
                reducedMotion = false
            )
        )
        assertEquals(
            "letters",
            launchSplashRevealStage(
                LaunchSplashMode.ANIMATED_WARM,
                elapsedMs = 350L,
                reducedMotion = false
            )
        )
        assertEquals(
            "sheen",
            launchSplashRevealStage(
                LaunchSplashMode.ANIMATED_WARM,
                elapsedMs = 650L,
                reducedMotion = false
            )
        )
        assertEquals(
            "hold",
            launchSplashRevealStage(
                LaunchSplashMode.ANIMATED_WARM,
                elapsedMs = 900L,
                reducedMotion = false
            )
        )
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
    fun `streak count stays within the draw budget`() {
        assertTrue(SPLASH_STREAK_COUNT in 1..12)
        assertTrue(SPLASH_CAPSULE_MAX_ALPHA in 0.01f..1f)
        assertFalse(SPLASH_STREAK_COUNT > 12)
    }
}
