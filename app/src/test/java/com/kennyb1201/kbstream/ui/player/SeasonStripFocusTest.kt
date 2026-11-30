package com.kennyb1201.kbstream.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The season strip's focus arithmetic (spec 2026-11-30, F1).
 *
 * The fourth "no visible focus indicator" was not a missing style: all four
 * marks rode on the chip's own `OnFocusChangeListener`, and when focus landed on
 * the strip's RecyclerView or on a chip's root, nothing fired and every mark was
 * absent at once. The adapter owns the focused position now, and this is the
 * policy it applies - pure, so it is checked here instead of on a television.
 */
class SeasonStripFocusTest {

    @Test
    fun `a move restyles exactly the chip it leaves and the chip it lands on`() {
        assertEquals(listOf(3), SeasonStripFocus.restyledPositions(current = null, next = 3))
        assertEquals(listOf(2, 5), SeasonStripFocus.restyledPositions(current = 2, next = 5))
        assertEquals(listOf(2), SeasonStripFocus.restyledPositions(current = 2, next = null))
    }

    @Test
    fun `the same position twice restyles nothing`() {
        // The chip's listener and the window's guard both report the same move.
        // Without this, every focus change would repaint two chips twice.
        assertEquals(emptyList<Int>(), SeasonStripFocus.restyledPositions(current = 4, next = 4))
        assertEquals(emptyList<Int>(), SeasonStripFocus.restyledPositions(current = null, next = null))
    }

    @Test
    fun `a chip's focus event names a position only while it has one`() {
        assertEquals(4, SeasonStripFocus.positionFor(focused = true, position = 4))
        assertNull("losing focus names nothing", SeasonStripFocus.positionFor(focused = false, position = 4))
        assertNull(
            "and a recycled chip has no position to name, so it must not take the marks",
            SeasonStripFocus.positionFor(focused = true, position = -1)
        )
    }
}
