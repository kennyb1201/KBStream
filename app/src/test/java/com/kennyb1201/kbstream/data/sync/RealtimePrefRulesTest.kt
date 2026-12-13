package com.kennyb1201.kbstream.data.sync

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * F5 (release blocker spec 2026-12-11): a realtime prefs row is validated by
 * owner, applied under a stamp gate, and a delete is a tombstone.
 *
 * The three field shapes behind this: a replayed event for a deleted profile
 * recreated its namespace (token stores included), an out-of-order pair ended on
 * the older value, and a DELETE followed by a stale UPSERT brought the row back.
 */
class RealtimePrefRulesTest {

    private val profiles = setOf("p1", "p2")
    private val deleted = setOf("p3")

    private fun readSource(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.isFile) return candidate.readText()
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relative")
    }

    @Test
    fun `a row for a deleted profile recreates nothing`() {
        assertFalse(
            RealtimePrefRules.ownerAllowed("p3", profiles, deleted)
        )
        assertEquals(
            RealtimePrefRules.DROP_DELETED_OWNER,
            RealtimePrefRules.outcome("p3", profiles, deleted, 5_000L, 0L, 0L)
        )
        assertEquals(
            RealtimePrefRules.DROP_UNKNOWN_OWNER,
            RealtimePrefRules.outcome("gone", profiles, deleted, 5_000L, 0L, 0L)
        )
    }

    @Test
    fun `a live profile and a legacy account-wide row still apply`() {
        assertTrue(RealtimePrefRules.ownerAllowed("p1", profiles, deleted))
        assertTrue("a legacy row has no profile to validate", RealtimePrefRules.ownerAllowed(null, profiles, deleted))
        assertEquals(
            RealtimePrefRules.APPLY,
            RealtimePrefRules.outcome("p1", profiles, deleted, 5_000L, 1_000L, 0L)
        )
    }

    @Test
    fun `an out-of-order pair ends at the newer value`() {
        // The older payload arrives second: it is stale against what was applied.
        assertTrue(RealtimePrefRules.isStale(4_000L, appliedMs = 9_000L))
        assertEquals(
            RealtimePrefRules.DROP_STALE,
            RealtimePrefRules.outcome("p1", profiles, deleted, 4_000L, 9_000L, 0L)
        )
        // The same stamp replayed is a duplicate, not a win.
        assertTrue(RealtimePrefRules.isStale(9_000L, appliedMs = 9_000L))
        // A newer one lands.
        assertFalse(RealtimePrefRules.isStale(9_001L, appliedMs = 9_000L))
    }

    @Test
    fun `the same stamp is held, not stale`() {
        // Field 2026-12-13: the next pull always re-reads the rows this device
        // applied last, so `secret rows:` said `=stale` for every one of them
        // while nothing was wrong. The gate is unchanged; only the word differs.
        assertTrue(RealtimePrefRules.sameStamp(9_000L, appliedMs = 9_000L))
        assertFalse(
            "a genuinely older sibling row is the one that is stale",
            RealtimePrefRules.sameStamp(4_000L, appliedMs = 9_000L)
        )
        assertFalse(RealtimePrefRules.sameStamp(9_001L, appliedMs = 9_000L))
        assertFalse("a legacy row has no stamp to hold", RealtimePrefRules.sameStamp(null, 9_000L))
        assertFalse(
            "and a key this device never applied has nothing to hold against",
            RealtimePrefRules.sameStamp(9_000L, appliedMs = 0L)
        )
        assertTrue(
            "the gate still drops the same stamp, so a duplicate is never applied twice",
            RealtimePrefRules.isStale(9_000L, appliedMs = 9_000L)
        )
    }

    @Test
    fun `a legacy payload is never gated by a stamp it does not have`() {
        assertFalse(RealtimePrefRules.isStale(null, appliedMs = 9_000L))
        assertEquals(
            RealtimePrefRules.APPLY,
            RealtimePrefRules.outcome("p1", profiles, deleted, null, 9_000L, 0L)
        )
    }

    @Test
    fun `a delete then a stale upsert stays deleted`() {
        assertTrue(RealtimePrefRules.isDeletedBy(8_000L, deletedMs = 10_000L))
        assertEquals(
            RealtimePrefRules.DROP_AFTER_DELETE,
            RealtimePrefRules.outcome("p1", profiles, deleted, 8_000L, 0L, 10_000L)
        )
        assertFalse("a genuinely newer write may restore the key", RealtimePrefRules.isDeletedBy(10_001L, deletedMs = 10_000L))
        assertEquals(
            RealtimePrefRules.APPLY,
            RealtimePrefRules.outcome("p1", profiles, deleted, 10_001L, 0L, 10_000L)
        )
    }

    @Test
    fun `the wiring validates the owner, serializes, and applies deletes`() {
        val sync = readSource("app/src/main/java/com/kennyb1201/kbstream/data/sync/SupabaseSync.kt")
        assertTrue(
            "a realtime prefs row is owner-checked before it is applied",
            sync.contains("RealtimePrefRules.ownerAllowed(owner, known, gone)")
        )
        assertTrue(
            "a DELETE event is handled before the payload is required",
            sync.contains("is io.github.jan.supabase.realtime.PostgresAction.Delete ->")
        )
        assertTrue(
            "and applied as a tombstone",
            sync.contains("PrefsPayloadApplier.applyDeletionForProfile(")
        )
        val payload = readSource("app/src/main/java/com/kennyb1201/kbstream/data/sync/SyncPrefsPayload.kt")
        assertTrue(
            "every apply runs under the per-key queue",
            payload.contains("prefsApplyMutex.withLock {")
        )
        assertTrue(
            "and records the applied stamp",
            payload.contains("PrefsApplyStamps.recordApplied(")
        )
        assertTrue(
            "a delete records its own stamp",
            payload.contains("PrefsApplyStamps.recordDeleted(")
        )
    }
}
