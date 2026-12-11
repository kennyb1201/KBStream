package com.kennyb1201.kbstream.data.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A stamped pins blob that shrinks (spec 2026-12-10, F5).
 *
 * A stamped blob is the sibling's state after this device's, so its omissions
 * are the only trace a deliberate unpin leaves - adopting it whole is what makes
 * an unpin reach the other TV. The same whole-replace is how ONE bad read
 * cascades: a device that pruned by mistake publishes the smaller set and every
 * sibling adopts it. So a removal is held once and applied on the next pull that
 * still omits it.
 */
class PinnedRailSyncAdoptionTest {

    private fun pin(id: String, source: LibrarySource = LibrarySource.BINGECAT_LIST) =
        LibraryHomeRailPin(source = source.name, id = id, name = "Rail $id")

    @Test
    fun `a sibling's shrink does not cascade on the first pull`() {
        val local = listOf(pin("a"), pin("b"))
        val adoption = adoptStampedPins(local, remote = emptyList(), pending = emptySet())

        assertEquals("both pins stay", local, adoption.pins)
        assertEquals("and both removals are held", 2, adoption.held.size)
        assertEquals(setOf(pin("a").key, pin("b").key), adoption.pending)
        assertTrue(adoption.removed.isEmpty())
    }

    @Test
    fun `the same removal on the next pull is applied, so an unpin propagates`() {
        val local = listOf(pin("a"), pin("b"))
        val first = adoptStampedPins(local, remote = emptyList(), pending = emptySet())
        val second = adoptStampedPins(
            local = local,
            remote = emptyList(),
            pending = first.pending
        )

        assertTrue("the deliberate unpin arrives on the confirming pull", second.pins.isEmpty())
        assertEquals(2, second.removed.size)
        assertTrue("and nothing is left pending", second.pending.isEmpty())
    }

    @Test
    fun `a pin the remote still carries is never held`() {
        val local = listOf(pin("a"), pin("b"))
        val adoption = adoptStampedPins(
            local,
            remote = listOf(pin("b")),
            pending = emptySet()
        )
        assertEquals("the carried pin is kept and the held one too", local, adoption.pins)
        assertEquals("only the omitted pin is held", listOf(pin("a")), adoption.held)
    }

    @Test
    fun `a remote pin replaces the local one with the same key`() {
        val renamed = LibraryHomeRailPin(
            source = LibrarySource.BINGECAT_LIST.name,
            id = "a",
            name = "New name"
        )
        val adoption = adoptStampedPins(
            local = listOf(pin("a")),
            remote = listOf(renamed),
            pending = emptySet()
        )
        assertEquals(listOf(renamed), adoption.pins)
    }

    @Test
    fun `a remote-only pin arrives`() {
        val adoption = adoptStampedPins(
            local = listOf(pin("a")),
            remote = listOf(pin("a"), pin("c")),
            pending = emptySet()
        )
        assertEquals(listOf(pin("a"), pin("c")), adoption.pins)
    }
}
