package com.kennyb1201.kbstream.benchmark

import android.view.KeyEvent
import androidx.benchmark.macro.BaselineProfileMode
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.MacrobenchmarkScope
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
 * F13 (spec 2026-12-16): cold start now runs three legs on the same traversal -
 * [CompilationMode.Full] (the old baseline), [CompilationMode.Partial] using the
 * installed baseline profile if available, and [CompilationMode.None] (no AOT at
 * all). Compare timeToInitialDisplayMs and timeToFullDisplayMs between them to
 * see what the baseline profile itself buys. The profile affects install-time /
 * cold compile and class-loading work, not steady-state fps.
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
     * Cold start to the first frame, then to a settled Home, with ART fully
     * compiled. This is the original leg and remains the upper bound.
     */
    @Test
    fun coldStartup() {
        measureColdStart(CompilationMode.Full())
    }

    /** Cold start with the baseline profile applied when the device has it. */
    @Test
    fun coldStartupPartialProfile() {
        measureColdStart(
            CompilationMode.Partial(
                baselineProfileMode = BaselineProfileMode.UseIfAvailable
            )
        )
    }

    /** Cold start with no ART compilation, to show what the profile adds. */
    @Test
    fun coldStartupNoProfile() {
        measureColdStart(CompilationMode.None())
    }

    /**
     * One cold-start leg: [StartupTimingMetric] reports timeToInitialDisplay and
     * timeToFullDisplay separately (the gap is the rail build), and
     * [FrameTimingMetric] rides along because startup always draws frames even
     * on an empty fresh install.
     */
    private fun measureColdStart(mode: CompilationMode) {
        benchmarkRule.measureRepeated(
            packageName = PACKAGE,
            metrics = listOf(StartupTimingMetric(), FrameTimingMetric()),
            iterations = ITERATIONS,
            startupMode = StartupMode.COLD,
            compilationMode = mode
        ) {
            coldStartJourney()
        }
    }

    private fun MacrobenchmarkScope.coldStartJourney() {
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
     * It is OPT-IN (2026-12-07) because it needs a Home with cards in it: an
     * account, rails, art. Run it against a signed-in device:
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
