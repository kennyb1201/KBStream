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
 * These drive [BingeCatHistoryWalk] directly - it takes its fetch, park and
 * delay as lambdas - so the rule is measured rather than pinned: a failed page
 * keeps the place, the next attempt starts at that cursor with the landed pages
 * intact, and a place older than one window is refused.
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
                cacheTtlMs = window,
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
                cacheTtlMs = window,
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
    fun `a place older than one cache window is not resumed`() {
        runBlocking {
            val walk = BingeCatHistoryWalk(maxPages = 50)
            walk.walk(
                mappedId = 7,
                profileId = "profile",
                tokenFingerprint = "token",
                nowMs = t0,
                cacheTtlMs = window,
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
                tokenFingerprint = "token",
                nowMs = t0 + window + 1L,
                cacheTtlMs = window,
                fetchPage = { cursor ->
                    asked += cursor
                    BingeCatHistoryFeed(nextCursor = null, items = listOf(item("b")))
                },
                isParked = { false },
                delayFor = { }
            )
            assertFalse("an old place is not a place to start from", walk.lastRunResumed)
            assertEquals("so the walk starts at page zero", listOf<String?>(null), asked)
        }
    }

    @Test
    fun `the park lapses inside the resume window`() {
        assertTrue(
            "the park must be shorter than the window the held place lives in, or " +
                "the next attempt can never offer it",
            BINGECAT_WALK_PARK_MS < window
        )
        assertEquals("ten minutes, two resumed attempts inside one window", 10L * 60_000L, BINGECAT_WALK_PARK_MS)
    }

    @Test
    fun `a resumable place lifts the failure backoff, and a served partial counts as cached`() {
        val repository = read("data/bingecat/BingeCatRepository.kt")
        val walk = repository
            .substringAfter("suspend fun watchedHistorySnapshot(")
            .substringBefore("suspend fun watchedHistoryPartial(")

        assertTrue(
            "the backoff is consulted only when there is no place to finish",
            walk.contains("val resumable = resumableHeldPlace(mapped, activeProfile, cacheToken(), nowMs)") &&
                walk.contains("resumable == null && failedRecently(nowMs)") &&
                walk.contains("resumableInside == null && failedRecently(nowMs)")
        )
        assertTrue(
            "and the place is this walk's own: guards and one window",
            repository.contains("held.matches(mapped, activeProfile, token)") &&
                repository.contains("nowMs - held.firstLandedAtMs < CACHE_TTL_MS")
        )
        assertTrue(
            "a partial served from memory or disk is an answered read, not a network one",
            repository.substringAfter("suspend fun watchedHistoryPartial(")
                .let { partial ->
                    partial.contains("BingeCatLegMeter.record(BingeCatLegMeter.HISTORY_CACHED)")
                }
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
