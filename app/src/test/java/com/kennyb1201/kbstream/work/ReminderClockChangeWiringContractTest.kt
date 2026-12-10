package com.kennyb1201.kbstream.work

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A clock change re-arms the reminders (2026-12-10).
 *
 * The jobs are armed with a delay, and WorkManager turns a delay into an
 * absolute wall-clock trigger. Setting the clock therefore moves every armed job
 * away from its program's start: forward and the job fires early, announces
 * nothing (the program has not begun) and is gone; backward and the program is
 * announced by the size of the jump. Nothing put it back - the schedule was only
 * rebuilt at app start and from the Settings toggle.
 *
 * Pinned as wiring, because the repair is the presence of a manifest receiver
 * rather than a rule: the receiver exists, the manifest actually targets it,
 * it subscribes to the ONE action that moves an absolute instant, and it calls
 * the same schedule the app already trusts. A rename that drops the manifest
 * entry leaves a build that looks fixed and loses reminders again.
 */
class ReminderClockChangeWiringContractTest {

    private val receiver = "work/ReminderClockChangeReceiver.kt"
    private val receiverSource by lazy { source(receiver) }
    private val manifest by lazy { projectFile("app/src/main/AndroidManifest.xml") }

    @Test
    fun `the manifest declares the receiver for TIME_SET`() {
        val entry = manifest.substringAfter("android:name=\".work.ReminderClockChangeReceiver\"")
            .substringBefore("</receiver>")
        assertTrue(
            "a receiver nothing targets never runs",
            manifest.contains("android:name=\".work.ReminderClockChangeReceiver\"")
        )
        assertTrue(
            "TIME_SET is the one action that moves an absolute trigger",
            entry.contains("<action android:name=\"android.intent.action.TIME_SET\" />")
        )
        assertFalse(
            "and only that one: a time zone change does not move an absolute " +
                "instant, so subscribing to it would be a re-arm that changes nothing",
            entry.contains("TIMEZONE_CHANGED")
        )
        assertTrue(
            "the system is the only sender; exported=false still receives system " +
                "broadcasts, and keeps another app from asking for the re-arm",
            entry.contains("android:exported=\"false\"")
        )
    }

    @Test
    fun `the receiver answers the same action the manifest names`() {
        assertTrue(
            "the class the manifest targets, in the package the app's other " +
                "receivers use",
            receiverSource.contains("class ReminderClockChangeReceiver : BroadcastReceiver()")
        )
        assertTrue(
            "the action is compared, not assumed - onReceive is also called for " +
                "whatever else the system delivers",
            receiverSource.contains("intent?.action != Intent.ACTION_TIME_CHANGED")
        )
    }

    @Test
    fun `the receiver re-arms through the schedule the app already trusts`() {
        assertTrue(
            "the same call the app start and the Settings toggle make, so a clock " +
                "change cannot invent a second, different schedule",
            receiverSource.contains("ReminderWorker.syncSchedule(")
        )
        assertTrue(
            "gated on the viewer's own toggle, or a clock change would arm " +
                "reminders on a profile that turned them off",
            receiverSource.contains("AppPreferences.getLiveReminderNotifications(appContext)")
        )
        assertTrue(
            "and a failure is logged, never thrown: a receiver that throws can " +
                "take the process with it",
            receiverSource.contains("runCatching {") && receiverSource.contains(".onFailure")
        )
    }

    private fun source(relative: String): String =
        projectFile("app/src/main/java/com/kennyb1201/kbstream/$relative")

    private fun projectFile(relative: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, prefix + relative)
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("not found above ${System.getProperty("user.dir")}: $relative")
    }
}
