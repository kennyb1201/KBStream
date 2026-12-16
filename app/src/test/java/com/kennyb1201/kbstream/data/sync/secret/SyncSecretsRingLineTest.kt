package com.kennyb1201.kbstream.data.sync.secret

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The `sync secrets:` line names restore outcome, retries and persist failure. */
class SyncSecretsRingLineTest {

    private val counts = SyncSecretTrace.Counts(plain = 0, enc = 24, pushed = 2, failed = 0)

    @Test
    fun `a locked read failure names the outcome and its retry count`() {
        val line = syncSecretsLine(
            counts = counts,
            ringState = "locked",
            skippedLocked = 0,
            restoreOutcome = "locked-read-failed",
            restoreRetries = 3,
            persistFailed = false
        )
        assertTrue(
            "outcome and retries are one readable pair",
            line.contains("ring restore=locked-read-failed retries=3")
        )
        assertTrue("the existing ring state remains", line.contains("ring=locked"))
        assertTrue("the existing skip wording remains", line.contains("skipped=0 (this run)"))
        assertFalse("no failure word when persistence succeeded", line.contains("persist=failed"))
    }

    @Test
    fun `an unlocked restore and a failed persist are both named`() {
        val line = syncSecretsLine(
            counts = counts,
            ringState = "unlocked",
            skippedLocked = 0,
            restoreOutcome = "unlocked",
            restoreRetries = 1,
            persistFailed = true
        )
        assertTrue(line.contains("ring restore=unlocked retries=1"))
        assertTrue(line.contains("ring persist=failed"))
    }

    @Test
    fun `a locked no-key outcome is named with zero retries`() {
        val line = syncSecretsLine(counts, "locked", 0, "locked-no-key", 0, false)
        assertTrue(line.contains("ring restore=locked-no-key retries=0"))
        assertFalse(line.contains("ring persist=failed"))
    }
}
