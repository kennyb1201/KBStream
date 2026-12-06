package com.kennyb1201.kbstream.benchmark

import android.view.KeyEvent
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * How long Home takes to put its rails up, and how the rail walk holds frames
 * (2026-12-06).
 *
 * The repo's performance work so far has been judged from field logs and from
 * what a capture showed on one box; this is the missing half - a number produced
 * by the same device twice, so a change can be compared instead of argued about.
 * The traversal mirrors the baseline profile capture in
 * `:baselineprofile`'s `BaselineProfileGenerator` on purpose: the profile teaches
 * ART the code the capture walks, and this measures that same walk.
 *
 * Neither test starts playback: a player session outlives the test process and
 * would leak into the next iteration's numbers.
 *
 * Run with a device attached (see README.md in this folder):
 *
 * ```
 * ./gradlew :benchmark:connectedBenchmarkAndroidTest
 * ```
 */
@RunWith(AndroidJUnit4::class)
class HomeBenchmark {

    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    /**
     * Cold start to the first frame, then to a settled Home.
     *
     * [StartupTimingMetric] reports `timeToInitialDisplay` and
     * `timeToFullDisplay` separately, and the gap between them is the rail build:
     * the first is what a viewer sees, the second is what they wait for before
     * the remote does anything useful.
     */
    @Test
    fun coldStartup() = benchmarkRule.measureRepeated(
        packageName = PACKAGE,
        metrics = listOf(StartupTimingMetric()),
        iterations = ITERATIONS,
        startupMode = StartupMode.COLD,
        compilationMode = CompilationMode.Full()
    ) {
        // The launch itself is performed by the rule for a non-null startupMode.
        pressHome()
        startActivityAndWait()
        // The rails are built after onCreate's dispatch, so the interesting cold
        // start ends where the app goes quiet rather than at the first frame.
        device.wait(Until.hasObject(By.pkg(PACKAGE)), TIMEOUT_MS)
        device.waitForIdle(SETTLE_MS)
    }

    /**
     * The rail walk: DOWN off the hero, then across the first rail.
     *
     * This is the interaction the TCL complaint was about - each D-pad step
     * composes newly visible tiles and decodes the art behind them - and it is
     * measured on frames, not wall clock, so a step that lands in 16 ms and one
     * that drops three frames are told apart.
     */
    @Test
    fun homeRailScroll() = benchmarkRule.measureRepeated(
        packageName = PACKAGE,
        metrics = listOf(FrameTimingMetric()),
        iterations = ITERATIONS,
        startupMode = StartupMode.WARM,
        compilationMode = CompilationMode.Full(),
        // Runs once per iteration after the warm launch and outside the measured
        // frame window: the walk needs a Home whose rails are already up, or it
        // measures the rail build instead of the walk.
        setupBlock = {
            device.wait(Until.hasObject(By.pkg(PACKAGE)), TIMEOUT_MS)
            device.waitForIdle(SETTLE_MS)
        }
    ) {
        // One DOWN leaves the hero and lands in the first rail; the RIGHTs are
        // the walk itself.
        device.pressKeyCode(KeyEvent.KEYCODE_DPAD_DOWN)
        device.waitForIdle(STEP_IDLE_MS)
        repeat(RAIL_STEPS) {
            device.pressKeyCode(KeyEvent.KEYCODE_DPAD_RIGHT)
            device.waitForIdle(STEP_IDLE_MS)
        }
    }

    private companion object {
        const val PACKAGE = "com.kennyb1201.kbstream"

        /** Five runs: enough for a median, short enough to sit through. */
        const val ITERATIONS = 5

        const val TIMEOUT_MS = 10_000L
        const val SETTLE_MS = 2_000L
        const val STEP_IDLE_MS = 400L
        const val RAIL_STEPS = 6
    }
}
