package com.kennyb1201.kbstream.ui.navigation

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The press a configuration change used to eat.
 *
 * Audit 2026-12-07, and the counterpart of SplashDeathMarkerTest: once the death
 * marker covered the hand-off it became clear that the hand-off itself could be
 * ended without dying. The press lived in composition state alone, and the two
 * values that describe it had two different reasons for not surviving an
 * activity re-create - `pendingAutoPlay` was `remember`ed, and the deep link's
 * `pendingTarget` is deliberately kept out of the shell's saved screen (a
 * persisted one re-fires the play after a process-death restore). So a theme or
 * profile `recreate()` mid-splash - a density change does it too, orientation
 * does not - came back with nothing to play: the splash vanished, no player
 * opened, and nothing was reported, because nothing had failed.
 *
 * The store is process-scoped on purpose. A ViewModel would also survive the
 * re-create, but this needs the other half too - "does not outlive the process" -
 * and the shell already has the platform's answer for the difference: a destroy
 * that is a re-creation says so.
 *
 * A JVM test cannot perform a re-create, so these read the wiring: the state
 * lives somewhere a re-create keeps, both phases put it there, the deep link
 * takes it back on arrival, and a real teardown throws it away.
 */
class HandoffSurvivesRecreateTest {

    private val main by lazy { read("com/kennyb1201/kbstream/MainActivity.kt") }

    @Test
    fun `the hand-off lives in a store a re-create keeps, not in remember`() {
        assertTrue(
            "a process-scoped store is what survives the activity being re-created " +
                "and still dies with the process",
            main.contains("private object HandoffMemory {")
        )
        assertTrue(
            "and both phases are held there: the resolve ...",
            main.contains("var pending by mutableStateOf<PendingPlay?>(null)")
        )
        assertTrue(
            "... and the Detail deep link that has not delivered yet",
            main.contains("var arrival by mutableStateOf<Screen.Detail?>(null)")
        )
        assertTrue(
            "the resolve is delegated to the store, so a re-create reads it back " +
                "instead of starting from null",
            main.contains("var pendingAutoPlay by HandoffMemory::pending")
        )
        assertFalse(
            "the remembered value is exactly what a re-create ate; it must not be back",
            main.contains("var pendingAutoPlay by remember {")
        )
    }

    @Test
    fun `both phases are held, and the attempt is dropped the moment it ends`() {
        assertTrue(
            "phase one, as it is taken",
            main.contains(
                "shellDetailAutoPlay != null -> HandoffMemory.hold(shellDetailAutoPlay)"
            )
        )
        assertTrue(
            "phase two, when the target is handed over",
            main.contains("shellPending != null -> HandoffMemory.hold(shellPending)")
        )
        assertTrue(
            "the player's own launch is not a phase, so it forgets: a restored " +
                "hand-off must never re-fire behind a session that is already up",
            main.contains("else -> HandoffMemory.forget()")
        )
    }

    @Test
    fun `the pre-phase attempt is held, republished and marked as a re-create`() {
        assertTrue(
            "the taken arrival is held in HandoffMemory and the attempt republishes it",
            main.contains("publishDetailAttempt(arrival, recreatedArrival)") &&
                main.contains("HandoffMemory.hold(arrival)")
        )
        assertTrue(
            "the re-taken fallback is visible in the trace",
            main.contains("val recreatedArrival = arrival != null && HandoffMemory.arrival === arrival") &&
                main.contains("if (recreated) \" recreate=true\" else \"\"")
        )
        assertTrue(
            "a retired or delivered arrival is cleared without touching pending",
            main.contains("fun forgetArrival() {") &&
                main.contains("HandoffMemory.forgetArrival()")
        )
        assertFalse(
            "the attempt is not rememberSaveable: process death never re-fires it",
            main.contains("rememberSaveable { mutableStateOf<Screen.Detail?>(null) }")
        )
    }

    @Test
    fun `a deep link that had not delivered is taken again on arrival`() {
        assertTrue(
            "the seam's slot dies with the re-create; the store is the fallback, " +
                "keyed to the page it belongs to or More Like This would take it",
            main.contains("?: HandoffMemory.arrival?.takeIf {") &&
                main.contains("it.type == current.type && it.id == current.id")
        )
    }

    @Test
    fun `a real teardown throws the hand-off away, a re-creation does not`() {
        assertTrue(
            "the platform's own answer for the difference, so a re-launch in the " +
                "same process cannot inherit an old press",
            main.contains("if (!isChangingConfigurations) HandoffMemory.forget()")
        )
    }

    private fun read(path: String): String {
        val file = File(findSourceRoot(), path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun findSourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }
}
