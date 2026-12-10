package com.kennyb1201.kbstream.data.reporting

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Press-to-picture is measured at the door, once per press, on every screen.
 *
 * The 2026-12-10 report ("button taps are still really laggy all through the
 * app") had frame lines that contradicted the complaint: Home's walk frames held
 * only 5 ms of app work, so the app was not recomposing on the press - but the
 * viewer's wait was never measured, and a wait is a different fault from a cost.
 * Settings and the Sports hub felt normal on the same box, so the sample has to
 * be taken somewhere that sees every screen.
 *
 * This pins that wiring: the press is noted in the ONE place every key passes
 * through, the frame it caused is read from the Choreographer callback posted
 * right after it, and the line reaches COPY DIAGNOSTICS. Instrumentation only -
 * nothing here changes a frame.
 */
class InputLatencyWiringContractTest {

    private val activity = source("MainActivity.kt")
    private val diagnostics = source("data/reporting/Diagnostics.kt")
    private val meter = source("data/reporting/InputLatency.kt")

    @Test
    fun `the press is noted in the activity's key dispatcher`() {
        assertTrue(
            "every key of every screen passes dispatchKeyEvent, including the ones " +
                "a node consumes before focus moves - the only place one pass-through " +
                "measurement can be taken",
            activity.contains("override fun dispatchKeyEvent(event: android.view.KeyEvent)") &&
                activity.contains("InputLatency.press(System.nanoTime())")
        )
        assertTrue(
            "a hold is one press: repeats are not measured as new waits",
            activity.contains("event.repeatCount == 0")
        )
        assertTrue(
            "and only a DOWN starts a wait - the release is not what the viewer " +
                "is waiting to see",
            activity.contains("event.action == android.view.KeyEvent.ACTION_DOWN")
        )
    }

    @Test
    fun `the frame is the next Choreographer callback, not a later one`() {
        assertTrue(
            "posted at the press so the first frame that press could have produced " +
                "is the one that closes the sample",
            activity.contains("Choreographer.getInstance().postFrameCallback(inputLatencyFrame)")
        )
        assertTrue(
            "one reusable callback, so a walk does not allocate one per press",
            activity.contains("private val inputLatencyFrame = android.view.Choreographer.FrameCallback")
        )
        assertTrue(
            "and it reads the same clock the press did",
            activity.contains("InputLatency.frame(System.nanoTime())")
        )
    }

    @Test
    fun `the line reaches the paste`() {
        assertTrue(
            "a section of its own, beside the frame lines it disagrees with",
            diagnostics.contains("report.begin(\"input\")") &&
                diagnostics.contains("InputLatency.line()")
        )
        assertFalse(
            "silent until a press is measured, so a short paste stays short",
            meter.contains("report.appendLine")
        )
    }

    @Test
    fun `an abandoned press cannot be blamed on the next one`() {
        assertTrue(
            "a window that closes mid-press leaves a pending press; measuring the " +
                "next press against it would report a wait that never happened",
            meter.contains("STALE_NS") && meter.contains("stale++")
        )
    }

    private fun source(relative: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate =
                    File(dir, "${prefix}src/main/java/com/kennyb1201/kbstream/$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source not found above ${System.getProperty("user.dir")}: $relative")
    }
}
