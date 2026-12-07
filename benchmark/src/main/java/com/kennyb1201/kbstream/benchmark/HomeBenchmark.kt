package com.kennyb1201.kbstream.benchmark

import android.view.KeyEvent
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Assume.assumeTrue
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
     *
     * [FrameTimingMetric] rides along (2026-12-07): the startup is the one
     * measurement a fresh install can always produce, because the splash and the
     * first Home frame are drawn whether or not the app has an account, a
     * playlist or rails to show. The rail walk below cannot say that, and on CI it
     * drew no frames at all - this is what the job reports instead.
     */
    @Test
    fun coldStartup() = benchmarkRule.measureRepeated(
        packageName = PACKAGE,
        metrics = listOf(StartupTimingMetric(), FrameTimingMetric()),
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
     *
     * It is OPT-IN (2026-12-07) because it needs a Home with cards in it: an
     * account, rails, art. A fresh emulator has none of those, the D-pad finds
     * nothing to move, the app draws no frames, and [FrameTimingMetric] then fails
     * the whole run with "At least one result is necessary, 0 found for
     * frameDurationCpuMs" - the CI failure this gate comes from. The launch is
     * COLD rather than WARM for the same class of reason: on the TV emulator a
     * warm launch never brought the app up, and the walk was injected into the
     * launcher. Run it against a signed-in device:
     *
     * ```
     * ./gradlew :benchmark:connectedBenchmarkAndroidTest \
     *   -Pandroid.testInstrumentationRunnerArguments.kbstream.railWalk=1
     * ```
     */
    @Test
    fun homeRailScroll() {
        assumeTrue(
            "the rail walk needs a populated Home - opt in with " +
                "-e kbstream.railWalk 1 on a signed-in device",
            InstrumentationRegistry.getArguments().getString(RAIL_WALK_ARG) == "1"
        )
        benchmarkRule.measureRepeated(
            packageName = PACKAGE,
            metrics = listOf(FrameTimingMetric()),
            iterations = ITERATIONS,
            startupMode = StartupMode.COLD,
            compilationMode = CompilationMode.Full(),
            // Runs once per iteration after the launch and outside the measured
            // frame window: the walk needs a Home whose rails are already up, or
            // it measures the rail build instead of the walk. The check is the
            // point - an app that never came up must say so, not press keys into
            // whatever is in front of it.
            setupBlock = {
                check(device.wait(Until.hasObject(By.pkg(PACKAGE)), TIMEOUT_MS)) {
                    "$PACKAGE never came up: nothing on screen after ${TIMEOUT_MS}ms"
                }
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
    }

    private companion object {
        const val PACKAGE = "com.kennyb1201.kbstream"

        /** Five runs: enough for a median, short enough to sit through. */
        const val ITERATIONS = 5

        const val TIMEOUT_MS = 10_000L
        const val SETTLE_MS = 2_000L
        const val STEP_IDLE_MS = 400L
        const val RAIL_STEPS = 6

        /** The instrumentation argument that opts the rail walk in (see above). */
        const val RAIL_WALK_ARG = "kbstream.railWalk"
    }
}
