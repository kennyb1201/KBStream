package com.kennyb1201.kbstream.baselineprofile

import android.view.KeyEvent
import androidx.benchmark.macro.MacrobenchmarkScope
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
 * `app/src/release/generated/baselineProfiles/baseline-prof.txt` and
 * `startup-prof.txt` (see `baselineProfile { saveInSrc = true }` in
 * app/build.gradle.kts), which are committed: they are input to the release
 * build, not build products. Without them the app still works - it just gets
 * the interpreted, slower first frames.
 *
 * F13 (spec 2026-12-16): two collects, not one. The first covers the startup
 * journey (application/Home first frame, rails, the rail walk, Detail) and is
 * flagged `includeInStartupProfile = true`, so only those methods are written
 * to the startup profile the system can compile at install time. The second
 * covers Search, Library and Settings with `includeInStartupProfile = false`,
 * so those whole-screen journeys stay in the baseline profile without inflating
 * the startup profile. Both tests call the same journey helpers below.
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
        rule.collect(packageName = PACKAGE, includeInStartupProfile = true) {
            coldStartToHome()
            firstRailWalk()
            openDetailAndBack()
            secondRailWalk()
        }
    }

    /**
     * Current cold journey remainder (fifth sweep Batch Baseline): splash ->
     * picker -> Home rails -> Detail -> player entry. The existing startup
     * journey covers cold splash and the first rail walk; adding the player
     * entry as its own collection keeps that path in the profile too.
     */
    @Test
    fun splashPickerHomeDetailPlayerJourney() {
        rule.collect(packageName = PACKAGE, includeInStartupProfile = true) {
            coldStartToHome()
            firstRailWalk()
            openDetailAndStartPlayer()
        }
    }

    @Test
    fun otherTopLevelScreens() {
        rule.collect(packageName = PACKAGE, includeInStartupProfile = false) {
            coldStartToHome()
            listOf("SEARCH", "LIBRARY", "SETTINGS").forEach { device.openChip(it) }
        }
    }

    /**
     * Phone touch journey (Batch H): scroll Home, open Detail, and return with
     * a swipe instead of the D-pad. Runs separately because UiAutomator's
     * gesture path is different from the TV remote path above.
     */
    @Test
    fun phoneTouchJourney() {
        rule.collect(packageName = PACKAGE, includeInStartupProfile = false) {
            coldStartToHome()
            val width = device.displayWidth
            val height = device.displayHeight
            device.swipe(width / 2, (height * 0.62f).toInt(), width / 2, (height * 0.2f).toInt(), 12)
            device.waitForIdle(STEP_IDLE_MS)
            device.click(width / 2, (height * 0.38f).toInt())
            device.waitForIdle(DETAIL_IDLE_MS)
            device.pressBack()
            device.waitForIdle(STEP_IDLE_MS)
        }
    }

    /** Guide entry journey: opens the live-TV guide from Home's top bar. */
    @Test
    fun guideEntryJourney() {
        rule.collect(packageName = PACKAGE, includeInStartupProfile = false) {
            coldStartToHome()
            device.openChip("GUIDE")
            device.waitForIdle(STEP_IDLE_MS)
        }
    }

    /** Player-start journey: cold path through picker, Detail and the stable Play tag. */
    @Test
    fun playerStartJourney() {
        rule.collect(packageName = PACKAGE, includeInStartupProfile = false) {
            coldStartToHome()
            firstRailWalk()
            openDetailAndStartPlayer()
        }
    }

    /**
     * Starts from a cold launch and waits for Home's rails to settle. The first
     * frame is up before the rails are: they are built after onCreate's
     * dispatch, so wait for the window to be quiet rather than stopping there.
     */
    private fun MacrobenchmarkScope.coldStartToHome() {
        pressHome()
        startActivityAndWait()
        device.wait(Until.hasObject(By.pkg(PACKAGE)), TIMEOUT_MS)
        device.waitForIdle(IDLE_MS)
        dismissOnboardingIfPresent()
        selectProfileIfPresent()
        device.waitForIdle(IDLE_MS)
    }

    private fun MacrobenchmarkScope.dismissOnboardingIfPresent() {
        val start = device.wait(Until.findObject(By.text("START BROWSING")), CHIP_TIMEOUT_MS)
        if (start != null) {
            start.click()
            check(device.wait(Until.gone(By.text("START BROWSING")), NAV_TIMEOUT_MS)) {
                "Onboarding START BROWSING did not dismiss"
            }
            device.waitForIdle(STEP_IDLE_MS)
        }
    }

    private fun MacrobenchmarkScope.selectProfileIfPresent() {
        if (device.wait(Until.hasObject(By.text("Who's watching?")), CHIP_TIMEOUT_MS)) {
            val tile = device.wait(
                Until.findObject(By.res(PACKAGE, "profile_picker_tile")),
                NAV_TIMEOUT_MS
            )
            if (tile != null) {
                tile.click()
            } else {
                // The landing already focuses the first tile, so OK selects it
                // even if the test tag is not exposed as a resource id.
                device.pressKeyCode(KeyEvent.KEYCODE_DPAD_CENTER)
            }
            check(device.wait(Until.gone(By.text("Who's watching?")), NAV_TIMEOUT_MS)) {
                "Profile picker did not close after selecting a profile"
            }
        }
    }

    private fun MacrobenchmarkScope.openDetailAndStartPlayer() {
        device.pressKeyCode(KeyEvent.KEYCODE_DPAD_CENTER)
        device.waitForIdle(DETAIL_IDLE_MS)
        val play = device.wait(
            Until.findObject(By.res(PACKAGE, "detail_play_button")),
            NAV_TIMEOUT_MS
        )
        if (play != null) {
            play.click()
            device.waitForIdle(DETAIL_IDLE_MS)
            device.pressKeyCode(KeyEvent.KEYCODE_BACK)
            device.waitForIdle(STEP_IDLE_MS)
        }
    }

    /**
     * One DOWN leaves the hero and lands in the first rail; the RIGHT presses
     * are the walk itself - each step composes newly visible tiles and decodes
     * the art behind them.
     */
    private fun MacrobenchmarkScope.firstRailWalk() {
        device.pressKeyCode(KeyEvent.KEYCODE_DPAD_DOWN)
        device.waitForIdle(STEP_IDLE_MS)
        repeat(RAIL_STEPS) {
            device.pressKeyCode(KeyEvent.KEYCODE_DPAD_RIGHT)
            device.waitForIdle(STEP_IDLE_MS)
        }
    }

    /**
     * The first Detail open and the way back. A rail card's CENTER is Detail -
     * playback starts from there, not from Home - so this reaches the load path
     * without a player session, which a profile capture must never start.
     */
    private fun MacrobenchmarkScope.openDetailAndBack() {
        device.pressKeyCode(KeyEvent.KEYCODE_DPAD_CENTER)
        device.waitForIdle(DETAIL_IDLE_MS)
        device.pressKeyCode(KeyEvent.KEYCODE_BACK)
        device.waitForIdle(STEP_IDLE_MS)
    }

    /**
     * The second rail walk runs with Home already built and populated: UP
     * leaves the rail for the top bar, DOWN drops back into it, and the RIGHTs
     * walk with the art in the disk cache.
     */
    private fun MacrobenchmarkScope.secondRailWalk() {
        device.pressKeyCode(KeyEvent.KEYCODE_DPAD_UP)
        device.waitForIdle(STEP_IDLE_MS)
        device.pressKeyCode(KeyEvent.KEYCODE_DPAD_DOWN)
        device.waitForIdle(STEP_IDLE_MS)
        repeat(RAIL_STEPS) {
            device.pressKeyCode(KeyEvent.KEYCODE_DPAD_RIGHT)
            device.waitForIdle(STEP_IDLE_MS)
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
        val text = when (label) {
            "SEARCH" -> "Search"
            "LIBRARY" -> "Library"
            "SETTINGS" -> "Settings"
            "GUIDE" -> "TV Guide"
            else -> label
        }
        var chip = wait(Until.findObject(By.text(text)), CHIP_TIMEOUT_MS)
        if (chip == null) {
            // Home's bar is hidden until Up on the top rail (or Left on a rail
            // head) summons it, so ask once before dropping the leg.
            pressKeyCode(KeyEvent.KEYCODE_DPAD_UP)
            waitForIdle(STEP_IDLE_MS)
            chip = wait(Until.findObject(By.text(text)), CHIP_TIMEOUT_MS)
        }
        if (chip == null) {
            pressKeyCode(KeyEvent.KEYCODE_DPAD_DOWN)
            waitForIdle(STEP_IDLE_MS)
            pressKeyCode(KeyEvent.KEYCODE_DPAD_UP)
            waitForIdle(STEP_IDLE_MS)
            chip = wait(Until.findObject(By.text(text)), CHIP_TIMEOUT_MS)
        }
        if (chip == null) return false
        chip.click()
        waitForIdle(DETAIL_IDLE_MS)
        pressKeyCode(KeyEvent.KEYCODE_BACK)
        waitForIdle(STEP_IDLE_MS)
        return true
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
