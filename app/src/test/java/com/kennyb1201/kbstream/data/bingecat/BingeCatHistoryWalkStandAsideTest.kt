package com.kennyb1201.kbstream.data.bingecat

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The watched-history walk gives way to a Home walk (2026-12-10, F3).
 *
 * The audit's rule is that no bulk pass may hold the disk, the CPU or a server
 * round trip while the viewer is moving - and this walk is the longest one the
 * app runs. Its stand-aside is injected rather than called here so the policy
 * stays a pure test: no clock, no gate, no Android.
 *
 * What is pinned is the ORDER (a page never starts before the stand-aside for
 * it has returned) and the RESULT (a walk that stood aside still lands the same
 * items, and its place still answers for the pages it landed). A wait that
 * changed either of those would be a different walk, not a quieter one.
 */
class BingeCatHistoryWalkStandAsideTest {

    private fun historyItem(id: String) = BingeCatHistoryItem(id = id, kind = "episodes", type = "show")

    private fun page(ids: List<String>, next: String?) =
        BingeCatHistoryFeed(activated = true, nextCursor = next, items = ids.map(::historyItem))

    private fun account(pages: Int): List<BingeCatHistoryFeed?> =
        (1..pages).map { index ->
            page(listOf("s$index"), next = if (index == pages) null else "c$index")
        }

    private class Recorder {
        val events = mutableListOf<String>()
    }

    @Test
    fun `every page waits its turn, and no page starts before the wait returns`() {
        val queue = ArrayDeque(account(3))
        val recorder = Recorder()

        val outcome = runBlocking {
            BingeCatHistoryWalk(maxPages = 50).walk(
                mappedId = 1L,
                profileId = "p",
                tokenFingerprint = "t",
                nowMs = 0L,
                fetchPage = { cursor ->
                    recorder.events += "fetch ${cursor ?: "start"}"
                    queue.removeFirstOrNull()
                },
                isParked = { false },
                delayFor = {},
                standAside = { recorder.events += "aside" }
            )
        }

        assertTrue(outcome is BingeCatHistoryWalk.Outcome.Complete)
        assertEquals(
            "each of the three pages stands aside exactly once, and never after it has been read",
            listOf("aside", "fetch start", "aside", "fetch c1", "aside", "fetch c2"),
            recorder.events
        )
    }

    @Test
    fun `standing aside does not change what the walk lands`() {
        fun items(outcome: BingeCatHistoryWalk.Outcome): List<String?> =
            (outcome as BingeCatHistoryWalk.Outcome.Complete).items.map { it.id }

        val plain = runBlocking {
            val queue = ArrayDeque(account(4))
            BingeCatHistoryWalk(maxPages = 50).walk(
                mappedId = 1L,
                profileId = "p",
                tokenFingerprint = "t",
                nowMs = 0L,
                fetchPage = { queue.removeFirstOrNull() },
                isParked = { false },
                delayFor = {}
            )
        }
        val stood = runBlocking {
            val queue = ArrayDeque(account(4))
            BingeCatHistoryWalk(maxPages = 50).walk(
                mappedId = 1L,
                profileId = "p",
                tokenFingerprint = "t",
                nowMs = 0L,
                fetchPage = { queue.removeFirstOrNull() },
                isParked = { false },
                delayFor = {},
                standAside = {}
            )
        }

        assertEquals(
            "the same account, the same timeline: a wait is not a different walk",
            items(plain),
            items(stood)
        )
    }

    @Test
    fun `a page that fails after the wait still keeps the pages that landed`() {
        // Two pages that answer, then a third that never does.
        val answers = ArrayDeque<BingeCatHistoryFeed?>(
            listOf(
                page(listOf("s1"), next = "c1"),
                page(listOf("s2"), next = "c2"),
                null
            )
        )
        val walk = BingeCatHistoryWalk(maxPages = 50)
        var waits = 0

        val outcome = runBlocking {
            walk.walk(
                mappedId = 1L,
                profileId = "p",
                tokenFingerprint = "t",
                nowMs = 0L,
                fetchPage = { answers.removeFirstOrNull() },
                isParked = { false },
                delayFor = {},
                standAside = { waits++ }
            )
        }

        assertTrue(outcome is BingeCatHistoryWalk.Outcome.Failed)
        assertEquals("two pages landed before the failure", 2, walk.lastRunPages)
        assertEquals("and its place is those two", 2, walk.resume?.pagesFetched)
        assertTrue("each attempt stood aside first", waits >= 3)
    }
}
