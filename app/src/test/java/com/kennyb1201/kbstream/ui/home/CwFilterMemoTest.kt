package com.kennyb1201.kbstream.ui.home

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The hidden/unaired decision, remembered per card (spec 2026-12-11, F2).
 *
 * A publish changes the list, so `cwFilterPass` used to decide every card again
 * on the frame that publish arrived - 134 identity matches on the 6898 paste's
 * late publishes, on the main thread, for a rail that had changed by a handful
 * of cards. The cache may only ever skip work it has already done for the SAME
 * inputs; a change of the hidden keys, the show names or the date must re-decide
 * everything, because a stale verdict is a hidden title on screen or a live one
 * withheld.
 */
class CwFilterMemoTest {

    private val today = LocalDate.of(2026, 12, 11)

    private fun card(id: String, title: String, episode: Int? = null) = UpNextItem(
        id = id,
        title = title,
        poster = null,
        badge = UpNextBadge.CONTINUE_WATCHING,
        showTitle = title,
        season = if (episode == null) null else 1,
        episode = episode,
        resumeSource = ResumeSource.TRAKT
    )

    @Test
    fun `a repeat pass over the same cards decides nothing twice`() {
        val memo = CwFilterMemo()
        val cards = listOf(card("trakt:1", "Alpha"), card("trakt:2", "Beta"))
        var decided = 0
        val decide: (UpNextItem) -> UpNextHiddenDecision = { item ->
            decided += 1
            upNextContinueWatchingDecision(item, emptySet(), emptyMap(), today)
        }

        memo.pass(cards, "v1", decide)
        assertEquals(2, decided)

        memo.pass(cards, "v1", decide)
        assertEquals("a republish that changes no card decides no card", 2, decided)
    }

    @Test
    fun `only the cards that arrived are decided`() {
        val memo = CwFilterMemo()
        val first = listOf(card("trakt:1", "Alpha"), card("trakt:2", "Beta"))
        var decided = 0
        val decide: (UpNextItem) -> UpNextHiddenDecision = { item ->
            decided += 1
            upNextContinueWatchingDecision(item, emptySet(), emptyMap(), today)
        }

        memo.pass(first, "v1", decide)
        decided = 0

        val grown = first + card("trakt:3", "Gamma")
        val pass = memo.pass(grown, "v1", decide)

        assertEquals("one new card, one decision", 1, decided)
        assertEquals(3, pass.size)
    }

    @Test
    fun `a change of the inputs re-decides everything`() {
        val memo = CwFilterMemo()
        val cards = listOf(card("trakt:1", "Alpha"), card("trakt:2", "Beta"))
        var decided = 0
        val decide: (UpNextItem) -> UpNextHiddenDecision = { item ->
            decided += 1
            upNextContinueWatchingDecision(item, emptySet(), emptyMap(), today)
        }

        memo.pass(cards, "v1", decide)
        decided = 0

        // The date moved at midnight, or the hidden set changed: same cards, new
        // version, and the old answers are not evidence for the new inputs.
        memo.pass(cards, "v2", decide)
        assertEquals(2, decided)
    }

    @Test
    fun `a cached verdict is the same verdict`() {
        val memo = CwFilterMemo()
        val cards = listOf(card("trakt:1", "Alpha"), card("trakt:2", "Beta"))
        // Any hidden key set works: the assertions are that the second pass
        // returns exactly what the first did, cached or not.
        val keys = setOf("show:alpha")
        var decided = 0
        val decide: (UpNextItem) -> UpNextHiddenDecision = { item ->
            decided += 1
            upNextContinueWatchingDecision(item, keys, emptyMap(), today)
        }

        val first = memo.pass(cards, "v1", decide)
        val second = memo.pass(cards, "v1", decide)

        assertEquals("the cache is warmed", 2, decided)
        assertEquals(
            first.map { (_, decision) -> decision.hidden to decision.dropped },
            second.map { (_, decision) -> decision.hidden to decision.dropped }
        )
        assertTrue("and nothing was withheld on the first pass either", first.none { it.second.hidden })
    }

    @Test
    fun `the cache is bounded`() {
        val memo = CwFilterMemo(max = 2)
        val decide: (UpNextItem) -> UpNextHiddenDecision = { item ->
            upNextContinueWatchingDecision(item, emptySet(), emptyMap(), today)
        }

        memo.pass(
            listOf(card("trakt:1", "Alpha"), card("trakt:2", "Beta"), card("trakt:3", "Gamma")),
            "v1",
            decide
        )

        assertEquals("a bounded map, never a leak", 2, memo.size())
    }
}
