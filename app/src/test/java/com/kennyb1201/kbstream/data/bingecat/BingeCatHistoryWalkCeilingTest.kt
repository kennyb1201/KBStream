package com.kennyb1201.kbstream.data.bingecat

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The watched-history walk's page budget, against a real account (2026-12-10).
 *
 * The fire-stick paste read `bingecat walk: pages=50 outcome=truncated resumed=1
 * parked=0 cached=0` beside `local: 6946 watched-cache`. Fifty pages at a
 * hundred rows is five thousand, so the walk spent its whole budget on an
 * account bigger than the budget, was refused as a timeline (m24), and held a
 * place that sits exactly ON the ceiling - a place no attempt can advance. That
 * account had never cached a history at all, so nothing BingeCat-sourced could
 * reach Home or Detail.
 *
 * The ceiling is what moved, in `BingeCatRepository.HISTORY_WALK_MAX_PAGES`, and
 * [BingeCatRequestVolumeContractTest] pins the declared number. This is the same
 * fact proved on the pure policy: an account the old budget cut in half now
 * finishes.
 */
class BingeCatHistoryWalkCeilingTest {

    private fun historyItem(id: String) = BingeCatHistoryItem(id = id, kind = "episodes", type = "show")

    private fun page(ids: List<String>, next: String?) =
        BingeCatHistoryFeed(activated = true, nextCursor = next, items = ids.map(::historyItem))

    /** A feed that runs to [pages] pages and then says there is no next one. */
    private fun account(pages: Int): List<BingeCatHistoryFeed> =
        (1..pages).map { index ->
            page(listOf("s$index"), next = if (index == pages) null else "c$index")
        }

    private fun walk(maxPages: Int) = BingeCatHistoryWalk(maxPages = maxPages)

    private fun BingeCatHistoryWalk.run(answers: List<BingeCatHistoryFeed?>): BingeCatHistoryWalk.Outcome {
        val queue = ArrayDeque(answers)
        return runBlocking {
            walk(
                mappedId = 7L,
                profileId = "profile-1",
                tokenFingerprint = "token-a",
                nowMs = 1_000L,
                fetchPage = { queue.removeFirstOrNull() },
                isParked = { false },
                delayFor = {}
            )
        }
    }

    @Test
    fun `the paste's account truncated at fifty pages, and finishes at the new ceiling`() {
        // The paste, replayed: the old ceiling stops this account dead and keeps
        // a place the walk can never advance.
        val cut = walk(maxPages = 50)
        val truncated = cut.run(account(60))
        assertTrue(truncated is BingeCatHistoryWalk.Outcome.Truncated)
        assertEquals("fifty pages of the sixty", 50, cut.lastRunPages)
        assertEquals("and the place sits on the ceiling", 50, cut.resume?.pagesFetched)

        // The same account, on the ceiling the repository now uses.
        val walk = walk(maxPages = 100)
        val outcome = walk.run(account(60))

        assertTrue(
            "sixty pages are inside the budget, so the walk sees its own end",
            outcome is BingeCatHistoryWalk.Outcome.Complete
        )
        assertEquals(60, (outcome as BingeCatHistoryWalk.Outcome.Complete).items.size)
        assertEquals(60, walk.lastRunPages)
        assertNull("a completed walk never holds a place", walk.resume)
    }
}
