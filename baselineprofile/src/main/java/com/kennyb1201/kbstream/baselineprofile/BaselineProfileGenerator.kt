package com.kennyb1201.kbstream.baselineprofile

import android.view.KeyEvent
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Captures the baseline profile for the app.
 *
 * How to run it (needs the device attached - a TV, a Fire TV stick or an
 * emulator, `adb devices` should list it):
 *
 * ```
 * ./gradlew :app:generateBaselineProfile
 * ```
 *
 * The result is written to
 * `app/src/release/generated/baselineProfiles/baseline-prof.txt` (see
 * `baselineProfile { saveInSrc = true }` in app/build.gradle.kts), which is
 * committed: it is input to the release build, not a build product. Without it
 * the app still works - it just gets the interpreted, slower first frames.
 *
 * What the profile covers is decided by what this test touches, so the
 * traversal below is the interesting part, not the test: it must reach the code
 * the user waits for. That is app start, the Home rails (where virtually all of
 * the cold-start cost sits: Application.onCreate enqueues WorkManager jobs and
 * builds the Coil loader, then the rail build fans out over network and
 * database work), a first Detail open, and - since spec 2026-12-08 (F3) - the
 * other top-level screens plus a second rail walk on a warm Home. Extend it -
 * and re-run it - when a screen gets slower, or when a new one joins the
 * startup path.
 *
 * `pressHome()` first is deliberate: it clears whatever the device was showing
 * (the launcher's own work is not ours to profile) so the capture starts from a
 * cold launch each iteration.
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun startupAndHome() {
        rule.collect(packageName = PACKAGE) {
            pressHome()
            startActivityAndWait()

            // The first frame is up; the rails are not. They are built after
            // onCreate's dispatch (addon manifest refresh, TMDB rails, the
            // Continue Watching cursor), so wait for the app's window to be
            // settled rather than stopping at the first frame - the profile is
            // worth most where the second of user-visible work happens.
            device.wait(Until.hasObject(By.pkg(PACKAGE)), TIMEOUT_MS)
            device.waitForIdle(IDLE_MS)

            // The first scroll (F2, 2026-11-20). Idling on a settled Home
            // captures the rail BUILD and nothing of the rail WALK, and the
            // walk is what the frame meter measures: focus moving card to
            // card, each step composing the newly visible tiles and decoding
            // the art behind them. One DOWN leaves the hero and lands in the
            // first rail; the RIGHT presses are the walk itself.
            device.pressKeyCode(KeyEvent.KEYCODE_DPAD_DOWN)
            device.waitForIdle(STEP_IDLE_MS)
            repeat(RAIL_STEPS) {
                device.pressKeyCode(KeyEvent.KEYCODE_DPAD_RIGHT)
                device.waitForIdle(STEP_IDLE_MS)
            }

            // The first Detail open and the way back. A rail card's CENTER is
            // the Detail screen - playback starts from there, not from Home -
            // so this reaches the load path without a player session, which a
            // profile capture must never start (it would outlive the test).
            device.pressKeyCode(KeyEvent.KEYCODE_DPAD_CENTER)
            device.waitForIdle(DETAIL_IDLE_MS)
            device.pressKeyCode(KeyEvent.KEYCODE_BACK)
            device.waitForIdle(STEP_IDLE_MS)

            // ── The four other top-level screens (spec 2026-12-08, F3) ────
            //
            // Home was the whole journey, so Search, Library and Settings ran
            // interpreted on every box even though they are one chip away and
            // Settings is where a viewer spends a minute at a time. Each leg
            // opens the destination and comes straight back, so the capture
            // stays on the cold-start path: no typing, no account, no player
            // session (a session would outlive the test).
            //
            // Found by LABEL, not by D-pad arithmetic, and skipped when the chip
            // is not there: Home's bar depends on the profile and on which
            // destinations the build shows, and a leg that cannot be reached
            // deterministically gets dropped rather than retried into green.
            listOf("SEARCH", "LIBRARY", "SETTINGS").forEach { device.openChip(it) }

            // ── Second rail walk ──────────────────────────────────────────
            //
            // The first walk composed the rail from nothing; this one runs with
            // Home already built and populated, which is the viewer's second
            // pass (and the one where the art is in the disk cache rather than
            // coming off the network). UP leaves the rail for the top bar,
            // DOWN drops back into the rail, and the RIGHTs are the walk.
            device.pressKeyCode(KeyEvent.KEYCODE_DPAD_UP)
            device.waitForIdle(STEP_IDLE_MS)
            device.pressKeyCode(KeyEvent.KEYCODE_DPAD_DOWN)
            device.waitForIdle(STEP_IDLE_MS)
            repeat(RAIL_STEPS) {
                device.pressKeyCode(KeyEvent.KEYCODE_DPAD_RIGHT)
                device.waitForIdle(STEP_IDLE_MS)
            }
        }
    }

    /**
     * Opens a Home top-bar chip by its label, then comes back.
     *
     * UiAutomator's click drives the chip's own accessibility action, which is
     * the same onClick the D-pad fires - no focus counting, so the leg does not
     * care where the bar starts or which chips precede it. Home is the only
     * screen with these labels in its bar, so the bar disappearing is the app
     * saying the destination opened; if it does not disappear the click did not
     * navigate and the leg is dropped WITHOUT pressing BACK (Back on Home would
     * leave the app and break every later leg).
     */
    private fun androidx.test.uiautomator.UiDevice.openChip(label: String): Boolean {
        val chip = wait(Until.findObject(By.text(label)), CHIP_TIMEOUT_MS) ?: return false
        chip.click()
        if (!wait(Until.gone(By.text("SEARCH")), NAV_TIMEOUT_MS)) return false
        waitForIdle(DETAIL_IDLE_MS)
        pressKeyCode(KeyEvent.KEYCODE_BACK)
        waitForIdle(STEP_IDLE_MS)
        return wait(Until.hasObject(By.text("SEARCH")), NAV_TIMEOUT_MS)
    }

    private companion object {
        const val PACKAGE = "com.kennyb1201.kbstream"
        const val TIMEOUT_MS = 10_000L
        const val IDLE_MS = 2_000L
        /** What one D-pad step needs to settle: a focus move and its art. */
        const val STEP_IDLE_MS = 400L
        /** The Detail page's first paint, which is the part worth profiling. */
        const val DETAIL_IDLE_MS = 2_500L
        const val RAIL_STEPS = 6

        /** How long to look for a top-bar chip before dropping that leg. */
        const val CHIP_TIMEOUT_MS = 4_000L

        /** A destination's first paint, or the way back from it. */
        const val NAV_TIMEOUT_MS = 8_000L
    }
}
