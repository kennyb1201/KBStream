package com.kennyb1201.kbstream.data.library

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The launch reconcile's two new questions (spec 2026-12-11, F5).
 *
 * The 6898 paste: `railReconcile total=7341 settle=2500 stoodAside=0 work=4841
 * sources=3 pruned=no`. Four point eight seconds of reads that changed nothing,
 * because a source already read this process was asked again and a pin set that
 * had not moved was checked again. These pin the rules that stop both - and the
 * cases where the pass MUST still run, because a skipped reconcile is only safe
 * while nothing could have changed.
 */
class RailReconcilePlanTest {

    private fun pin(source: LibrarySource, id: String) =
        LibraryHomeRailPin(source = source.name, id = id, name = "Rail $id")

    private val trakt = pin(LibrarySource.TRAKT_LIST, "my-shows")
    private val mdblist = pin(LibrarySource.MDBLIST_LIST, "id:8123")

    @Before
    fun setUp() = RailReconcileCache.resetForTest()

    @After
    fun tearDown() = RailReconcileCache.resetForTest()

    // ── the signature ──────────────────────────────────────────────────────

    @Test
    fun `the pins signature is the pin set, order included`() {
        val a = railPinsSignature(listOf(trakt, mdblist))
        assertEquals(
            "the same pins in the same order are the same set",
            a,
            railPinsSignature(listOf(trakt, mdblist))
        )
        assertTrue(
            "a different pin is a different set",
            a != railPinsSignature(listOf(trakt))
        )
        assertTrue(
            "order is part of the set: Home's rail order is the pin order",
            a != railPinsSignature(listOf(mdblist, trakt))
        )
        assertEquals("no pins is its own key", "", railPinsSignature(emptyList()))
    }

    // ── skip: only when nothing could have changed ──────────────────────────

    @Test
    fun `a clean pass on the same pins inside the TTL is skipped`() {
        assertTrue(
            shouldSkipRailReconcile(
                pinsKey = "k",
                lastCleanKey = "k",
                lastCleanAtMs = 1_000L,
                adoptedAtMs = 0L,
                nowMs = 1_500L,
                ttlMs = 1_000L
            )
        )
    }

    @Test
    fun `a changed pin set runs the pass`() {
        assertFalse(
            "a new pin is a list nobody has checked",
            shouldSkipRailReconcile("new", "old", 1_000L, 0L, 1_500L, 10_000L)
        )
        assertFalse(
            "a first pass has no clean answer to stand on",
            shouldSkipRailReconcile("k", null, 1_000L, 0L, 1_500L, 10_000L)
        )
    }

    @Test
    fun `a sync adoption since the clean pass runs it again`() {
        assertFalse(
            "an adopted pin set is new evidence, even when the keys match",
            shouldSkipRailReconcile("k", "k", 1_000L, 1_200L, 1_500L, 10_000L)
        )
    }

    @Test
    fun `an expired clean pass runs it again`() {
        assertFalse(
            shouldSkipRailReconcile("k", "k", 1_000L, 0L, 11_000L, 10_000L)
        )
        assertTrue(
            "and the boundary itself is still inside",
            shouldSkipRailReconcile("k", "k", 1_000L, 0L, 10_999L, 10_000L)
        )
    }

    @Test
    fun `a clock that moved backwards is not a skip`() {
        assertFalse(
            "an age below zero says the clock is wrong, not that the pass is fresh",
            shouldSkipRailReconcile("k", "k", 5_000L, 0L, 1_000L, 10_000L)
        )
    }

    // ── cache: an answer this process already has ──────────────────────────

    @Test
    fun `a source answers hit inside the TTL and net after it`() {
        assertEquals("never read", "net", railSourceMode(null, 1_000L))
        assertEquals("read just now", "hit", railSourceMode(1_000L, 1_500L, 1_000L))
        assertEquals("read a moment too long ago", "net", railSourceMode(1_000L, 2_000L, 1_000L))
    }

    @Test
    fun `the cache serves and files one answer per source`() {
        val rows = listOf(
            libraryHomeRailLiveList(
                LibraryList(
                    id = 7,
                    name = "Shows",
                    itemCount = 3,
                    source = LibrarySource.TRAKT_LIST,
                    remoteId = "my-shows"
                )
            )
        )
        RailReconcileCache.put(LibrarySource.TRAKT_LIST.name, rows, 1_000L)

        assertEquals(
            "the answer is the one this process read",
            rows,
            RailReconcileCache.cached(LibrarySource.TRAKT_LIST.name, 1_500L)
        )
        assertNull(
            "and an expired answer is not an answer",
            RailReconcileCache.cached(
                LibrarySource.TRAKT_LIST.name,
                1_000L + RAIL_RECONCILE_TTL_MS
            )
        )
        assertNull(
            "a source nobody read is absent, never empty",
            RailReconcileCache.cached(LibrarySource.MDBLIST_LIST.name, 1_500L)
        )
    }

    @Test
    fun `an adoption clears the clean marker the next launch skips by`() {
        RailReconcileCache.markClean("k", 1_000L)
        assertTrue(RailReconcileCache.shouldSkip("k", 1_500L))

        RailReconcileCache.noteAdoption(1_600L)
        assertFalse(
            "the pass must run so the adopted pins are checked",
            RailReconcileCache.shouldSkip("k", 1_700L)
        )
    }
}
