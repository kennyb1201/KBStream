package com.kennyb1201.kbstream.data.sync.secret

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The bounded retry rules for the local key-ring restore (spec 2026-12-15, F2). */
class SyncRingRestoreRulesTest {

    @Test
    fun `the outcome words match the diagnostics contract`() {
        assertEquals("unlocked", SyncRingRestoreRules.Outcome.UNLOCKED.word)
        assertEquals("locked-no-key", SyncRingRestoreRules.Outcome.LOCKED_NO_KEY.word)
        assertEquals("locked-read-failed", SyncRingRestoreRules.Outcome.LOCKED_READ_FAILED.word)
    }

    @Test
    fun `a failed read retries only until the bound`() {
        assertTrue(SyncRingRestoreRules.shouldRetry(SyncRingRestoreRules.ReadResult.READ_FAILED, 0))
        assertTrue(SyncRingRestoreRules.shouldRetry(SyncRingRestoreRules.ReadResult.READ_FAILED, 2))
        assertFalse(SyncRingRestoreRules.shouldRetry(SyncRingRestoreRules.ReadResult.READ_FAILED, 3))
        assertFalse(SyncRingRestoreRules.shouldRetry(SyncRingRestoreRules.ReadResult.NO_KEY, 0))
        assertFalse(SyncRingRestoreRules.shouldRetry(SyncRingRestoreRules.ReadResult.UNLOCKED, 0))
    }

    @Test
    fun `retry delays stay short, linear and bounded`() {
        assertEquals(150L, SyncRingRestoreRules.retryDelayMs(1))
        assertEquals(300L, SyncRingRestoreRules.retryDelayMs(2))
        assertEquals(450L, SyncRingRestoreRules.retryDelayMs(3))
        assertEquals(450L, SyncRingRestoreRules.retryDelayMs(99))
        assertEquals(150L, SyncRingRestoreRules.retryDelayMs(0))
    }

    @Test
    fun `every read result maps to one diagnostic outcome`() {
        assertEquals(
            SyncRingRestoreRules.Outcome.UNLOCKED,
            SyncRingRestoreRules.outcomeFor(SyncRingRestoreRules.ReadResult.UNLOCKED)
        )
        assertEquals(
            SyncRingRestoreRules.Outcome.LOCKED_NO_KEY,
            SyncRingRestoreRules.outcomeFor(SyncRingRestoreRules.ReadResult.NO_KEY)
        )
        assertEquals(
            SyncRingRestoreRules.Outcome.LOCKED_READ_FAILED,
            SyncRingRestoreRules.outcomeFor(SyncRingRestoreRules.ReadResult.READ_FAILED)
        )
    }
}
