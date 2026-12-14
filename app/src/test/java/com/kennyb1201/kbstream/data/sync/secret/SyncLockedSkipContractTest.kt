package com.kennyb1201.kbstream.data.sync.secret

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The locked-ring path that lost Dad's tracker keys (field 2026-12-13).
 *
 * The account's SECRET rows were in the cloud. The Fire Stick's ring was locked, so
 * `openForApply` returned null for every one of them and the pull skipped them in
 * silence: the device had the profile, had no keys, and said nothing. The skip is
 * counted now, and the unlock prompt asks for the password on that count - so the
 * three things pinned here are the gate itself, the trace it feeds, and the
 * prompt's condition.
 */
class SyncLockedSkipContractTest {

    private val blobs = read("com/kennyb1201/kbstream/data/sync/secret/SyncSecretBlobs.kt")
    private val trace = read("com/kennyb1201/kbstream/data/sync/secret/SyncSecretTrace.kt")
    private val prompt = read("com/kennyb1201/kbstream/ui/sync/SyncRingUnlockPrompt.kt")

    @Test
    fun `a row this device cannot open is counted, not just dropped`() {
        assertTrue(
            "F-locked: no key on this device is a counted skip",
            blobs.contains("SyncSecretTrace.recordSkippedLocked(prefKey)")
        )
        assertTrue(
            "F-locked: the counter grows under one lock, so a pull cannot lose a row",
            trace.contains("fun recordSkippedLocked(prefKey: String)")
        )
        assertTrue(
            "and the count is state a screen can watch, not only a number in a paste",
            trace.contains("val skippedLockedFlow: StateFlow<Int>")
        )
    }

    @Test
    fun `the count resets with the other counters`() {
        val reset = trace.substringAfter("internal fun reset()")
        assertTrue(
            "a test that reads the count must not inherit the previous case's",
            reset.contains("skippedWhileLocked = 0") && reset.contains("lockedSkips.value = 0")
        )
    }

    @Test
    fun `the unlock prompt asks for the password on a skipped key row`() {
        assertTrue(
            "F-locked: profiles present is no longer a reason to stay silent",
            prompt.contains("SyncSecretTrace.skippedLockedFlow.collectAsStateWithLifecycle()")
        )
        // The condition itself is a rule now (2026-12-13, F1+F2), and it is
        // asserted by behaviour in SyncRingLaunchDialogContractTest: the two
        // strings this pin used to read moved into SyncRingDialogRules, and a
        // source-contains pin on a moved string is a false alarm, not a test.
        assertTrue(
            "F-locked: the prompt's condition is the rule, not an `if` in the composable",
            prompt.contains("SyncRingDialogRules.shouldPromptUnlock(")
        )
        assertTrue(
            "and the press still goes through the sign-in's own unlock, then one sync",
            prompt.contains("SupabaseSync.unlockRingWithPassword(context, password)")
        )
    }

    @Test
    fun `a device that holds its key is never asked`() {
        assertTrue(
            "F-locked: the composable returns before drawing on the rule's answer",
            prompt.contains("if (!needsPassword) return") &&
                prompt.contains("if (!showing) return")
        )
        assertEquals(
            "one dialog per state, not a stack of them: the password prompt and the " +
                "reconnect notice",
            2,
            countOf(prompt, "AlertDialog(")
        )
    }

    private fun countOf(text: String, token: String): Int {
        var found = 0
        var from = text.indexOf(token)
        while (from >= 0) {
            found++
            from = text.indexOf(token, from + token.length)
        }
        return found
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
