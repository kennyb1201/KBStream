package com.kennyb1201.kbstream.ui.home

import com.kennyb1201.kbstream.data.settings.ResumeAuthority
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Smoothness round 3 follow-up, Batch C (spec 2026-12-17). */
class CwAdvanceHoldTest {

    private val local = UpNextItem(
        id = "history:tt1:1:1",
        title = "Paused Show",
        poster = null,
        badge = UpNextBadge.CONTINUE_WATCHING,
        parentId = "tt1",
        parentType = "series",
        season = 1,
        episode = 1,
        historyRowId = "tt1:1:1",
        recencyTimestamp = 1_000L
    )

    private fun advance(parentId: String, title: String, episode: Int) = UpNextItem(
        id = "nextup:$parentId",
        title = title,
        poster = null,
        badge = UpNextBadge.NEXT_UP,
        subtitle = "Up Next - S1E$episode",
        parentId = parentId,
        parentType = "series",
        season = 1,
        episode = episode,
        recencyTimestamp = 3_000L
    )

    @Test
    fun `an advance partial holds cards not yet re-derived until settle removes only on positive evidence`() =
        runBlocking {
            val a = advance("tt9", "Show A", 6)
            val b = advance("tt10", "Show B", 4)
            val published = mutableListOf<List<UpNextItem>>()
            var finished = emptySet<String>()
            val traces = mutableListOf<String>()
            val arrivals = ContinueWatchingArrivals(
                localCards = listOf(local),
                resumeAuthority = ResumeAuthority.DEFAULT,
                previousTrackerCards = listOf(a, b),
                locallyFinished = { items -> items.filterNot { it.parentId in finished } },
                dismiss = { items -> items },
                publish = { items, _ -> published += items },
                trace = { line -> traces += line },
                coalesceMs = 0L
            )

            arrivals.publishLocal()
            assertEquals(listOf("Paused Show", "Show A", "Show B").sorted(), published.last().map { it.title }.sorted())

            // Partial walk derives only A: B is held, not removed.
            arrivals.arriveLocalAdvance(listOf(a), settled = false)
            assertEquals(
                "the partial subset must not shrink the rail",
                listOf("Paused Show", "Show A", "Show B").sorted(),
                published.last().map { it.title }.sorted()
            )
            assertTrue(traces.any { it.contains("advance held=1") })

            // Positive evidence removes B even while the partial leg is running.
            finished = setOf("tt10")
            arrivals.arriveLocalAdvance(listOf(a), settled = false)
            assertEquals(listOf("Paused Show", "Show A").sorted(), published.last().map { it.title }.sorted())

            // Settle removes B for good; final set matches the unheld path.
            finished = emptySet()
            arrivals.arriveLocalAdvance(listOf(a), settled = true)
            assertEquals(listOf("Paused Show", "Show A").sorted(), published.last().map { it.title }.sorted())
        }
}
