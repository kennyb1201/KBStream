package com.kennyb1201.kbstream.data.bingecat

import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The walk's resume, end to end (spec 2026-12-09, F4).
 *
 * The 11:34 paste read `pages=17 failed resumed=0 parked=1` on an account whose
 * walk could not finish. The held place was not broken - it was unreachable: the
 * park and the resume window were both one cache window, so by the time a walk
 * was allowed to run again the place it would have resumed from had expired, and
 * every attempt bought the first pages over. `resumed=0` was the arithmetic.
 *
 * The 2026-12-10 08:34 paste read `pages=42 failed resumed=0` on a build that
 * carried that fix, so the window was still the fault - the walk's own first page
 * had aged past 30 minutes while the attempt was still paging. Resuming has no
 * clock now: only the guards decide, because finishing a walk this account cannot
 * finish quickly is always cheaper than starting it again.
 *
 * These drive [BingeCatHistoryWalk] directly - it takes its fetch, park and
 * delay as lambdas - so the rule is measured rather than pinned: a failed page
 * keeps the place, the next attempt starts at that cursor with the landed pages
 * intact however long the account was parked, and a place that belongs to another
 * token is refused.
 */
class BingeCatWalkResumeTest {

    private val t0 = 1_000_000L
    private val window = 30L * 60_000L

    private fun item(id: String) = BingeCatHistoryItem(id = id)

    @Test
    fun `a walk that fails at page three keeps its place and the next walk continues from it`() {
        runBlocking {
            val walk = BingeCatHistoryWalk(maxPages = 50)
            val firstAsked = mutableListOf<String?>()
            val first = walk.walk(
                mappedId = 7,
                profileId = "profile",
                tokenFingerprint = "token",
                nowMs = t0,
                fetchPage = { cursor ->
                    firstAsked += cursor
                    when (cursor) {
                        null -> BingeCatHistoryFeed(nextCursor = "c1", items = listOf(item("a")))
                        "c1" -> BingeCatHistoryFeed(nextCursor = "c2", items = listOf(item("b")))
                        else -> null
                    }
                },
                isParked = { false },
                delayFor = { }
            )

            assertTrue("a page that never answers is a failed walk", first is BingeCatHistoryWalk.Outcome.Failed)
            assertFalse("the first run had nothing to resume from", walk.lastRunResumed)
            assertEquals("the two answered pages stay counted", 2, walk.lastRunPages)
            assertEquals("and held", "c2", walk.resume?.cursor)
            assertEquals(listOf<String?>(null, "c1", "c2", "c2", "c2"), firstAsked)

            val secondAsked = mutableListOf<String?>()
            val second = walk.walk(
                mappedId = 7,
                profileId = "profile",
                tokenFingerprint = "token",
                nowMs = t0 + 10L * 60_000L,
                fetchPage = { cursor ->
                    secondAsked += cursor
                    if (cursor == "c2") {
                        BingeCatHistoryFeed(nextCursor = null, items = listOf(item("c")))
                    } else {
                        null
                    }
                },
                isParked = { false },
                delayFor = { }
            )

            assertTrue("the attempt after the park resumes", walk.lastRunResumed)
            assertEquals("at the page that did not answer, not page zero", listOf<String?>("c2"), secondAsked)
            val complete = second as BingeCatHistoryWalk.Outcome.Complete
            assertEquals(
                "and the answer carries the pages the first attempt landed",
                listOf("a", "b", "c"),
                complete.items.map { it.id }
            )
            assertNull("a complete walk lets its place go", walk.resume)
        }
    }

    @Test
    fun `a place is resumed however long the account was parked`() {
        runBlocking {
            val walk = BingeCatHistoryWalk(maxPages = 50)
            val first = walk.walk(
                mappedId = 7,
                profileId = "profile",
                tokenFingerprint = "token",
                nowMs = t0,
                fetchPage = { cursor ->
                    when (cursor) {
                        null -> BingeCatHistoryFeed(nextCursor = "c1", items = listOf(item("a")))
                        else -> null
                    }
                },
                isParked = { false },
                delayFor = { }
            )
            assertTrue(first is BingeCatHistoryWalk.Outcome.Failed)
            assertNotNull(walk.resume)

            // Two walk parks and a serving window later: the attempt that died at
            // page 42 of 50 on the 2026-12-10 paste took longer than the window,
            // and that is what it looked like from here.
            val asked = mutableListOf<String?>()
            val second = walk.walk(
                mappedId = 7,
                profileId = "profile",
                tokenFingerprint = "token",
                nowMs = t0 + 3 * window,
                fetchPage = { cursor ->
                    asked += cursor
                    BingeCatHistoryFeed(nextCursor = null, items = listOf(item("b")))
                },
                isParked = { false },
                delayFor = { }
            )
            assertTrue("the pages are still worth finishing", walk.lastRunResumed)
            assertEquals("so it starts where it stopped", listOf<String?>("c1"), asked)
            assertTrue(second is BingeCatHistoryWalk.Outcome.Complete)
            assertEquals(
                "and the answer carries both pages",
                listOf("a", "b"),
                (second as BingeCatHistoryWalk.Outcome.Complete).items.map { it.id }
            )
        }
    }

    @Test
    fun `a place that belongs to another token is refused`() {
        runBlocking {
            val walk = BingeCatHistoryWalk(maxPages = 50)
            walk.walk(
                mappedId = 7,
                profileId = "profile",
                tokenFingerprint = "token",
                nowMs = t0,
                fetchPage = { cursor ->
                    when (cursor) {
                        null -> BingeCatHistoryFeed(nextCursor = "c1", items = listOf(item("a")))
                        else -> null
                    }
                },
                isParked = { false },
                delayFor = { }
            )
            assertNotNull(walk.resume)
            val asked = mutableListOf<String?>()
            walk.walk(
                mappedId = 7,
                profileId = "profile",
                tokenFingerprint = "reconnected-token",
                nowMs = t0 + 1_000L,
                fetchPage = { cursor ->
                    asked += cursor
                    BingeCatHistoryFeed(nextCursor = null, items = listOf(item("b")))
                },
                isParked = { false },
                delayFor = { }
            )
            assertFalse("another connection's pages are not this walk's", walk.lastRunResumed)
            assertEquals("so it starts at page zero", listOf<String?>(null), asked)
        }
    }

    @Test
    fun `the park lapses inside the resume window`() {
        assertTrue(
            "the park is bounded: a rate-limited account is not left idle until the " +
                "next process",
            BINGECAT_WALK_PARK_MS < window
        )
        assertEquals("ten minutes", 10L * 60_000L, BINGECAT_WALK_PARK_MS)
    }

    @Test
    fun `a resumable place lifts the failure backoff, and a served partial counts as cached`() {
        val repository = read("data/bingecat/BingeCatRepository.kt")
        val walk = repository
            .substringAfter("suspend fun watchedHistorySnapshot(")
            .substringBefore("suspend fun watchedHistoryPartial(")

        assertTrue(
            "the backoff is consulted only when there is no place to finish",
            walk.contains("val resumable = resumableHeldPlace(mapped, activeProfile, cacheToken())") &&
                walk.contains("resumable == null && failedRecently(nowMs)") &&
                walk.contains("resumableInside == null && failedRecently(nowMs)")
        )
        assertTrue(
            "and the place is this walk's own: guards, and no clock that can expire " +
                "it while the walk it belongs to is still paging",
            repository.contains("held.matches(mapped, activeProfile, token)") &&
                repository.substringAfter("private fun resumableHeldPlace(")
                    .substringBefore("private fun failedRecently(")
                    .let { place -> !place.contains("firstLandedAtMs") }
        )
        assertTrue(
            "a partial served from memory or disk is an answered read, not a network one",
            repository.substringAfter("suspend fun watchedHistoryPartial(")
                .let { partial ->
                    partial.contains("BingeCatLegMeter.record(BingeCatLegMeter.HISTORY_CACHED)")
                }
        )
    }

    // ── F5: the place survives the process ────────────────────────────────

    private fun show(id: String, season: Int, episode: Int) = BingeCatHistoryItem(
        type = "show",
        show = BingeCatMedia(
            ids = if (id.startsWith("tmdb:")) {
                BingeCatIds(tmdb = id.removePrefix("tmdb:").toInt())
            } else {
                BingeCatIds(imdb = id)
            }
        ),
        episodes = listOf(BingeCatHistoryEpisodeEntry(season = season, number = episode))
    )

    private fun seed(walk: BingeCatHistoryWalk, cursor: String, pages: Int) {
        val landed = BingeCatWatchedSnapshot(
            shows = listOf(BingeCatWatchedShow(parentId = "tt1", episodes = setOf(1 to 1)))
        )
        walk.seed(
            BingeCatHistoryWalk.Resume(
                items = bingeCatHistoryItems(landed),
                cursor = cursor,
                pagesFetched = pages,
                firstLandedAtMs = t0,
                mappedId = 7,
                profileId = "profile",
                tokenFingerprint = "token"
            )
        )
    }

    @Test
    fun `a place kept by an earlier process is continued, not bought again`() {
        runBlocking {
            val walk = BingeCatHistoryWalk(maxPages = 50)
            // What the prefix record holds after a launch that died at page 49.
            seed(walk, cursor = "c49", pages = 49)

            val asked = mutableListOf<String?>()
            val outcome = walk.walk(
                mappedId = 7,
                profileId = "profile",
                tokenFingerprint = "token",
                nowMs = t0 + 60L * 60_000L,
                fetchPage = { cursor ->
                    asked += cursor
                    BingeCatHistoryFeed(
                        nextCursor = null,
                        items = listOf(show("tt2", 1, 2))
                    )
                },
                isParked = { false },
                delayFor = { }
            )

            assertTrue("the next process resumes", walk.lastRunResumed)
            assertEquals("at the page that did not answer", listOf<String?>("c49"), asked)
            assertEquals("and counts the pages it did not re-buy", 50, walk.lastRunPages)
            val complete = outcome as BingeCatHistoryWalk.Outcome.Complete
            assertEquals(
                "the answer is the whole timeline, not the tail the restart fetched",
                listOf("tt1", "tt2"),
                bingeCatWatchedSnapshot(complete.items).shows.map { it.parentId }
            )
        }
    }

    @Test
    fun `a kept cursor that no longer answers is dropped instead of pinning the walk`() {
        runBlocking {
            val walk = BingeCatHistoryWalk(maxPages = 50)
            seed(walk, cursor = "gone", pages = 49)

            val first = walk.walk(
                mappedId = 7,
                profileId = "profile",
                tokenFingerprint = "token",
                nowMs = t0,
                fetchPage = { null },
                isParked = { false },
                delayFor = { }
            )

            assertTrue("the page did not answer", first is BingeCatHistoryWalk.Outcome.Failed)
            assertNull(
                "a cursor the server has forgotten is not a place: holding it would " +
                    "spend every later attempt on the same dead page",
                walk.resume
            )

            val asked = mutableListOf<String?>()
            walk.walk(
                mappedId = 7,
                profileId = "profile",
                tokenFingerprint = "token",
                nowMs = t0 + 1_000L,
                fetchPage = { cursor ->
                    asked += cursor
                    BingeCatHistoryFeed(nextCursor = null, items = listOf(show("tt2", 1, 2)))
                },
                isParked = { false },
                delayFor = { }
            )
            assertFalse("so the next attempt starts over", walk.lastRunResumed)
            assertEquals(listOf<String?>(null), asked)
        }
    }

    @Test
    fun `a page lost to a park keeps the place, because the cursor is not the fault`() {
        runBlocking {
            val walk = BingeCatHistoryWalk(maxPages = 50)
            seed(walk, cursor = "c49", pages = 49)

            val outcome = walk.walk(
                mappedId = 7,
                profileId = "profile",
                tokenFingerprint = "token",
                nowMs = t0,
                fetchPage = { null },
                isParked = { true },
                delayFor = { }
            )

            assertTrue(outcome is BingeCatHistoryWalk.Outcome.Failed)
            assertEquals("the place is kept", "c49", walk.resume?.cursor)
            assertEquals(49, walk.resume?.pagesFetched)
            assertTrue("and so are its pages", walk.resume?.items?.isNotEmpty() == true)
        }
    }

    @Test
    fun `the rows rebuilt from a folded snapshot fold back to the same picture`() {
        val snapshot = bingeCatWatchedSnapshot(
            listOf(show("tt1", 1, 2), show("tt1", 1, 1), show("tmdb:95396", 4, 10))
        )

        assertEquals(
            "a restored place must fold to the pages it was written from, or a " +
                "restart would answer a shortened timeline",
            snapshot,
            bingeCatWatchedSnapshot(bingeCatHistoryItems(snapshot))
        )
    }

    private fun read(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(
                    dir,
                    "${prefix}src/main/java/com/kennyb1201/kbstream/$relative"
                )
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source not found: $relative")
    }
}
