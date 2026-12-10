package com.kennyb1201.kbstream.work

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Both guide screens arm a reminder through the same gate (audit 2026-12-10).
 *
 * The rule already existed and was already tested ([WorkPolicies.shouldArmReminder])
 * and the startup re-arm already used it. The two screens did not: the TV asked
 * only "has it started?" and the phone asked nothing at all. Arming is where the
 * harm is, because `ReminderWorker.arm` turns an already-started program into a
 * ZERO delay, and a zero delay runs the notifier at once - so the phone buzzed
 * "starting now" for a program that began twenty minutes earlier, on the one
 * path the TV deliberately refused.
 *
 * This pins the call site rather than the rule: two screens, one gate.
 */
class ReminderArmGateContractTest {

    private val tv = source("ui/iptv/GuideScreen.kt")
    private val phone = source("ui/mobile/GuideScreenMobile.kt")

    @Test
    fun `the phone arms through the gate`() {
        val gate = phone.indexOf("WorkPolicies.shouldArmReminder(")
        val arm = phone.indexOf("ReminderWorker.arm(appContext, key, startUtcMillis)")
        assertTrue("the phone guard must call the shared rule", gate >= 0)
        assertTrue("and the arm must sit after it", arm > gate)
        assertTrue(
            "the gate needs the end time too - a program that ended hours ago is " +
                "as unarmable as one that started",
            phone.substring(gate, arm).contains("endUtcMillis")
        )
    }

    @Test
    fun `the TV arms through the same gate`() {
        val gate = tv.indexOf("WorkPolicies.shouldArmReminder(")
        val arm = tv.indexOf("ReminderWorker.arm(appContext, reminderKey, startUtcMillis)")
        assertTrue("the TV guard must call the shared rule", gate >= 0)
        assertTrue("and the arm must sit after it", arm > gate)
    }

    @Test
    fun `neither screen arms on a bare start-time test`() {
        assertFalse(
            "`start > now` was the TV's own half-rule; the phone had none at all",
            tv.contains("if (startUtcMillis > System.currentTimeMillis())")
        )
    }

    @Test
    fun `one arm per screen`() {
        // A second arm added beside the gate is the drift this test exists for.
        assertEquals("GuideScreen.kt", 1, count(tv, "ReminderWorker.arm("))
        assertEquals("GuideScreenMobile.kt", 1, count(phone, "ReminderWorker.arm("))
    }

    private fun count(text: String, needle: String): Int {
        var found = 0
        var at = text.indexOf(needle)
        while (at >= 0) {
            found++
            at = text.indexOf(needle, at + needle.length)
        }
        return found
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
