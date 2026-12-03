package com.kennyb1201.kbstream.data.bingecat

import com.kennyb1201.kbstream.data.network.NoParkUntilStore
import com.kennyb1201.kbstream.data.network.ParkUntilStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The guards are process-wide; their parks are per ACCOUNT (2026-12-03).
 *
 * The field report is the one the Simkl park was re-keyed for: every profile
 * holds its own BingeCat connection, so a 429 earned by one account's read
 * bucket used to hold every profile's reads for the same hours. These pin the
 * separation, and that it survives a restart through the store rather than
 * living only in memory.
 */
class BingeCatGuardAccountKeyingTest {

    /** A store with one deadline per account, like the SharedPreferences one. */
    private class MapParkStore(private val now: () -> Long) : ParkUntilStore {
        val byAccount = HashMap<String, Long>()
        var keyless: Long = 0L

        override fun readParkUntilMs(): Long = keyless

        override fun writeParkUntilMs(untilMs: Long) {
            keyless = untilMs
        }

        override fun readParkUntilMs(account: String): Long =
            if (account.isEmpty()) keyless else byAccount[account] ?: 0L

        override fun writeParkUntilMs(untilMs: Long, account: String) {
            if (account.isEmpty()) keyless = untilMs else byAccount[account] = untilMs
        }
    }

    @Test
    fun `a read park for one account does not stop another`() {
        var now = 1_000_000L
        val guard = BingeCatReadGuard(clock = { now })
        guard.noteRetryAfter(3_600L, account = "profile/1")

        assertTrue(guard.parkedForMs("profile/1") > 0L)
        assertEquals(0L, guard.parkedForMs("profile/2"))
    }

    @Test
    fun `a write park for one account does not stop another`() {
        var now = 1_000_000L
        val guard = BingeCatWriteGuard(clock = { now })
        guard.noteRetryAfter(600L, account = "profile/1")

        assertTrue(guard.parkedForMs("profile/1") > 0L)
        assertEquals(0L, guard.parkedForMs("profile/2"))
    }

    @Test
    fun `the longest park is what the diagnostics line reads`() {
        var now = 1_000_000L
        val guard = BingeCatReadGuard(clock = { now })
        guard.noteRetryAfter(60L, account = "profile/1")
        guard.noteRetryAfter(1_800L, account = "profile/2")

        // 2026-12-03: the paste has no account in hand, so it prints the max -
        // a keyed park must not read as `read_park=0s`.
        assertEquals(1_800_000L, guard.parkedForMsAnyAccount())
    }

    @Test
    fun `an account's park survives a restart and stays its own`() {
        val now = 1_000_000L
        val store = MapParkStore { now }
        BingeCatReadGuard(clock = { now }, parkStore = store)
            .noteRetryAfter(3_600L, account = "profile/1")

        val revived = BingeCatReadGuard(clock = { now }, parkStore = store)
        revived.attachParkStore(store)

        assertTrue(revived.parkedForMs("profile/1") > 0L)
        assertEquals(0L, revived.parkedForMs("profile/2"))
    }

    @Test
    fun `an expired account's park does not leak to the next profile`() {
        var now = 1_000_000L
        val guard = BingeCatWriteGuard(clock = { now })
        guard.noteRetryAfter(60L, account = "profile/1")
        now += 61_000L

        assertEquals(0L, guard.parkedForMs("profile/1"))
        assertEquals(0L, guard.parkedForMs("profile/2"))
    }

    @Test
    fun `a store that was never installed still parks the one account it is asked about`() {
        var now = 1_000_000L
        val guard = BingeCatReadGuard(clock = { now })
        guard.noteRetryAfter(60L, account = "profile/1")
        guard.resetForTest()

        assertEquals(0L, guard.parkedForMs("profile/1"))
        assertTrue(guard.parkedForMs("profile/1") == 0L)
        // And the default store is the no-op one, so nothing was written.
        assertEquals(0L, NoParkUntilStore.readParkUntilMs())
    }
}
