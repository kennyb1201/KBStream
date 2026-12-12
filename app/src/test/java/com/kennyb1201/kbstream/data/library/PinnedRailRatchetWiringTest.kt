package com.kennyb1201.kbstream.data.library

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * F4 (release blocker spec 2026-12-11): a pin prune cannot be ratcheted or
 * waited out, a held adoption heals the cloud blob, and a local re-pin spends
 * the hold.
 *
 * The guard is driven by [PinnedRailGuardTest]; this file pins the wiring the
 * pure rule cannot see, because it needs Android stores to run.
 */
class PinnedRailRatchetWiringTest {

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
    fun `a re-pin spends the held removal for the same ref`() {
        val rails = readSource(
            "app/src/main/java/com/kennyb1201/kbstream/data/library/LibraryHomeRails.kt"
        )
        assertTrue(
            "the write path looks at what a sync adoption is holding",
            rails.contains("PinnedRailStateStore.pendingSyncRemovals(context)")
        )
        assertTrue(
            "and drops the holds a re-pinned ref had",
            rails.contains("PinnedRailStateStore.putPendingSyncRemovals(context, pending - rePinned)")
        )
        // The pure half: with the hold spent, a stale blob that omits the pin
        // keeps it and re-holds rather than removing it.
        val pin = LibraryHomeRailPin("BINGECAT_LIST", "ref-1", "Anime")
        val adoption = adoptStampedPins(
            local = listOf(pin),
            remote = emptyList(),
            pending = emptySet()
        )
        assertEquals(listOf(pin), adoption.pins)
        assertTrue(adoption.removed.isEmpty())
        assertEquals(setOf(pin.key), adoption.pending)
    }

    @Test
    fun `a held adoption republishes the kept pins instead of waiting`() {
        val sync = readSource(
            "app/src/main/java/com/kennyb1201/kbstream/data/sync/SyncPrefsPayload.kt"
        )
        assertTrue(
            "a hold self-heals the account blob",
            sync.contains("adoption.held.isNotEmpty()")
        )
        assertTrue(
            "by REPUBLISHING the adopted set - write() would read the kept pin as " +
                "a re-pin and spend the very hold the republish exists for",
            sync.contains("LibraryHomeRails\n                    .republish(context, adopted)")
        )
        assertTrue(
            "and only for the profile on screen, whose store the builder reads",
            sync.contains("ProfileManager\n                    .activeProfile.value?.id")
        )
    }

    @Test
    fun `the guard state survives a restart with its pending count`() {
        val store = readSource(
            "app/src/main/java/com/kennyb1201/kbstream/data/library/PinnedRailStateStore.kt"
        )
        assertTrue(
            "the pending count is persisted",
            store.contains("\${state.lastGoodCount},\${state.collapseSeenAtMs},\${state.pendingLowerCount}")
        )
        assertTrue(
            "and a two-part line from an older build still parses",
            store.contains("if (parts.size < 2 || parts.size > 3) return@forEach")
        )
    }

    @Test
    fun `the diagnostics words cover every outcome`() {
        assertEquals("collapse", PINNED_RAIL_GUARD_COLLAPSE)
        assertEquals("ratchet-wait", PINNED_RAIL_GUARD_RATCHET_WAIT)
        assertEquals("prune", PINNED_RAIL_GUARD_PRUNE)
        assertTrue("a clean answer stays silent", PINNED_RAIL_GUARD_NONE.isEmpty().not())
        assertFalse("and a hold is not reported as a prune", PINNED_RAIL_GUARD_RATCHET_WAIT == PINNED_RAIL_GUARD_PRUNE)
    }
}
