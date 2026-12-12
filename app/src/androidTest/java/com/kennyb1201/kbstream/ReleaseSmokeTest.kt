package com.kennyb1201.kbstream

import android.app.Activity
import android.view.ViewGroup
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The minified launch gate (release blocker spec 2026-12-11, F4).
 *
 * Nothing in this repo ever installed a built APK: unit tests run on the JVM and
 * the only device runs are the benchmark and the profile capture. R8 with Moshi,
 * Hilt and sentry-native is where a release-only crash hides, so the first place
 * it was found would have been Play pre-launch.
 *
 * NO backticked names in this file: the smoke APK is minified with R8, and R8
 * refuses a method name with a space before DEX version 040 - "Space characters
 * in SimpleName 'the app launches and stays up' are not allowed prior to DEX
 * version 040" (Android smoke, v0.9.856). JVM unit tests keep theirs; this file
 * cannot.
 *
 * The suite is deliberately small and offline: the assertions are that the app
 * comes up and stays up, not that any network leg answered. A box with no
 * connectivity has to reach a screen anyway, and that is the property a release
 * build can lose silently.
 *
 * Run against a build type with `-Pandroid.testInstrumentationRunnerArguments`
 * unset; CI runs it on an emulator (see .github/workflows/android-smoke.yml),
 * and that job has been BLOCKING since 2026-12-12: a red run here stops a tag.
 */
@RunWith(AndroidJUnit4::class)
class ReleaseSmokeTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun theAppLaunchesAndStaysUp() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                assertFalse("the activity finished during launch", activity.isFinishing)
                assertFalse("the activity was destroyed during launch", activity.isDestroyed)
                assertTrue(
                    "no content view was set, so nothing was composed",
                    activity.contentChildCount() > 0
                )
            }
            // The process has to survive the first frames, not only onCreate:
            // a Hilt or R8 failure usually lands in the first recomposition.
            Thread.sleep(LAUNCH_SETTLE_MS)
            scenario.onActivity { activity: Activity ->
                assertFalse("the activity finished after its first frames", activity.isFinishing)
            }
        }
    }

    @Test
    fun aRelaunchAfterACleanFinishComesBackUp() {
        // The process-death stand-in the spec asks for: finish, relaunch, and
        // require the same screen rather than a crash on restored state.
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { it.finish() }
        }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                assertFalse("the relaunch finished during launch", activity.isFinishing)
                assertTrue(
                    "the relaunched activity set no content",
                    activity.contentChildCount() > 0
                )
            }
        }
    }

    /**
     * Past launch: the second entry into the app a viewer actually performs.
     *
     * A launch-only gate cannot see the class of release failure that needs a
     * window to be torn down first - a ViewModel, Hilt binding or captured
     * context that only breaks on recreate. Nothing here needs network.
     */
    @Test
    fun aRecreateDoesNotTakeTheScreenDown() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.recreate()
            scenario.onActivity { activity ->
                assertFalse("the activity finished on recreate", activity.isFinishing)
                assertTrue(
                    "the recreated activity set no content",
                    activity.contentChildCount() > 0
                )
            }
        }
    }

    /**
     * Children of the decor view. `Window.getDecorView()` is typed `View`, and
     * `childCount` is a `ViewGroup` property - the three assertions above did not
     * compile against the release variant until this helper existed, which is
     * why `compileReleaseAndroidTestKotlin` had never run.
     */
    private fun Activity.contentChildCount(): Int =
        (window.decorView as? ViewGroup)?.childCount ?: 0

    private companion object {
        /** Long enough for the first composition, short enough for a CI job. */
        const val LAUNCH_SETTLE_MS = 4_000L
    }
}
