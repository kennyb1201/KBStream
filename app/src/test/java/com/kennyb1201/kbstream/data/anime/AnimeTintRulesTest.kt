package com.kennyb1201.kbstream.data.anime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Which anime entries tint calendar episodes (spec 2026-11-29, audit G12 F2).
 *
 * The bug this pins: the calendar only ever read anime for the SHOW SET, which
 * filters COMPLETED entries because only a finished show proves a caught-up
 * show. A tint is not a caught-up statement, so reusing that filter would have
 * left every IN_PROGRESS anime untinted - the same missing tint the audit found,
 * one status narrower.
 */
class AnimeTintRulesTest {

    private fun entry(
        progress: Int,
        status: AnimeTrackerStatus,
        title: String = "A Show"
    ) = AnimeTrackerEntry(
        titles = listOf(title),
        progress = progress,
        episodes = 12,
        status = status
    )

    @Test
    fun `a completed anime tints every episode it has watched`() {
        val tinted = AnimeTintRules.watchedEntries(
            listOf(entry(12, AnimeTrackerStatus.COMPLETED))
        )

        assertEquals(1, tinted.size)
    }

    @Test
    fun `an in-progress anime tints what it has watched`() {
        val tinted = AnimeTintRules.watchedEntries(
            listOf(entry(5, AnimeTrackerStatus.IN_PROGRESS))
        )

        assertEquals(
            "an IN_PROGRESS entry is the field case: half-watched, and its watched " +
                "episodes must tint while the rest do not",
            5,
            tinted.single().progress
        )
    }

    @Test
    fun `a paused or dropped anime keeps the episodes it watched`() {
        val tinted = AnimeTintRules.watchedEntries(
            listOf(entry(3, AnimeTrackerStatus.OTHER))
        )

        assertEquals(
            "a tint is history, not a follow state: OTHER holds planning, paused and dropped",
            1,
            tinted.size
        )
    }

    @Test
    fun `an entry with no progress tints nothing`() {
        assertTrue(
            AnimeTintRules.watchedEntries(
                AnimeTrackerStatus.entries.map { status -> entry(0, status) }
            ).isEmpty()
        )
    }

    @Test
    fun `the filter never looks at status`() {
        val all = AnimeTrackerStatus.entries.map { status -> entry(1, status) }

        assertEquals(
            "every status with progress must survive the filter",
            all.size,
            AnimeTintRules.watchedEntries(all).size
        )
    }
}
