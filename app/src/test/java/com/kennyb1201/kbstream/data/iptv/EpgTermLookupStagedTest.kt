package com.kennyb1201.kbstream.data.iptv

import com.kennyb1201.kbstream.data.iptv.db.EpgProgramRow
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch C: bounded staged EPG lookups stay deterministic and serial-equivalent. */
class EpgTermLookupStagedTest {

    private fun row(channelId: String, title: String) = EpgProgramRow(
        channelId = channelId,
        title = title,
        description = null,
        category = null,
        startUtcMillis = 1_000L,
        endUtcMillis = 2_000L,
    )

    @Test
    fun `nickname answer skips abbreviation and fallback`() = runBlocking {
        var likes = 0
        val lookup = EpgTermLookup(
            indexed = { terms, _ ->
                if (terms == listOf("jets", "lightning")) listOf(row("c1", "Jets at Lightning")) else emptyList()
            },
            like = { _, _ ->
                likes++
                emptyList()
            },
        )
        val result = lookup.rowsStaged(
            listOf(
                EpgTermLookup.Question(
                    terms = listOf("jets", "lightning"),
                    abbreviationTerms = listOf("wpg", "tb"),
                )
            ),
            60,
        ).single()
        assertEquals(listOf("c1"), result.hit.rows.map { it.channelId })
        assertFalse(result.hit.fallback)
        assertEquals("no LIKE scan is issued when the nickname index answered", 0, likes)
        assertEquals("only the nickname FTS ran", 1, result.lookups)
    }

    @Test
    fun `abbreviation rows answer and skip the LIKE scan`() = runBlocking {
        var likes = 0
        val lookup = EpgTermLookup(
            indexed = { terms, _ ->
                if (terms == listOf("wpg", "tb")) listOf(row("c2", "WPG @ TB")) else emptyList()
            },
            like = { _, _ ->
                likes++
                emptyList()
            },
        )
        val result = lookup.rowsStaged(
            listOf(
                EpgTermLookup.Question(
                    terms = listOf("jets", "lightning"),
                    abbreviationTerms = listOf("wpg", "tb"),
                )
            ),
            60,
        ).single()
        assertEquals(listOf("c2"), result.hit.rows.map { it.channelId })
        assertFalse(result.hit.fallback)
        assertEquals("an abbreviation answer never spends a LIKE scan", 0, likes)
    }

    @Test
    fun `the memo answers the same question for the same guide without a lookup`() = runBlocking {
        var indexes = 0
        var likes = 0
        val memo = EpgOutcomeMemo()
        val lookup = EpgTermLookup(
            indexed = { _, _ ->
                indexes++
                emptyList()
            },
            like = { _, _ ->
                likes++
                emptyList()
            },
            memo = memo,
            guideKey = { "guide-1" },
        )
        val question = EpgTermLookup.Question(
            terms = listOf("jets", "lightning"),
            abbreviationTerms = listOf("wpg", "tb"),
        )
        lookup.rowsStaged(listOf(question), 60)
        val firstIndexes = indexes
        val firstLikes = likes
        lookup.resetBudget()
        val memoHit = lookup.rowsStaged(listOf(question), 60).single()
        assertEquals("the second pass issued no SQL lookup", firstIndexes, indexes)
        assertEquals("and spent no LIKE budget again", firstLikes, likes)
        assertEquals("the memo hit is counted", 1, lookup.stats().memoHits)
        assertTrue(memoHit.hit.rows.isEmpty())
        // A new guide stamp invalidates the remembered answer.
        val otherGuide = EpgTermLookup(
            indexed = { _, _ ->
                indexes++
                emptyList()
            },
            like = { _, _ -> emptyList() },
            memo = memo,
            guideKey = { "guide-2" },
        )
        otherGuide.rowsStaged(listOf(question), 60)
        assertEquals("a new guide stamp asks again", firstIndexes + 2, indexes)
    }

    @Test
    fun `a deadline cut returns the answers already in hand`() = runBlocking {
        val lookup = EpgTermLookup(
            indexed = { terms, _ ->
                if (terms == listOf("jets", "lightning")) listOf(row("c1", "Jets at Lightning")) else {
                    delay(200)
                    emptyList()
                }
            },
            like = { _, _ -> emptyList() },
            deadlineMs = 50L,
        )
        val questions = listOf(
            EpgTermLookup.Question(terms = listOf("jets", "lightning"), likeFallback = false),
            EpgTermLookup.Question(terms = listOf("slow", "team"), likeFallback = false),
        )
        val results = lookup.rowsStaged(questions, 60, maxParallel = 1)
        assertEquals(listOf("c1"), results[0].hit.rows.map { it.channelId })
        assertTrue("the cut is reported", lookup.stats().deadlineHit)
        assertTrue(lookup.stats().slowestMs >= 0)
    }

    @Test
    fun `like budget is bounded and deterministic at twenty`() = runBlocking {
        var likes = 0
        val lookup = EpgTermLookup(
            indexed = { _, _ -> emptyList() },
            like = { _, _ ->
                likes++
                emptyList()
            },
        )
        val questions = (0 until 23).map { index ->
            EpgTermLookup.Question(
                terms = listOf("away$index", "home$index"),
                abbreviationTerms = listOf("aw$index", "hm$index"),
            )
        }
        val results = lookup.rowsStaged(questions, 60)
        assertEquals(23, results.size)
        assertEquals("twenty LIKE scans per pass, no more", 20, likes)
        assertTrue(results.all { it.hit.rows.isEmpty() })
        assertEquals("the scan budget is spent", 0, lookup.fallbacksRemaining)
    }

    @Test
    fun `parallel stage never exceeds four in flight`() = runBlocking {
        val inFlight = AtomicInteger(0)
        val maxSeen = AtomicInteger(0)
        val indexed: suspend (List<String>, Int) -> List<EpgProgramRow> = { _, _ ->
            val now = inFlight.incrementAndGet()
            while (true) {
                val previous = maxSeen.get()
                if (now <= previous || maxSeen.compareAndSet(previous, now)) break
            }
            delay(25)
            inFlight.decrementAndGet()
            emptyList()
        }
        val lookup = EpgTermLookup(
            indexed = indexed,
            like = { _, _ -> emptyList() },
            maxFallbacks = 0,
        )
        val questions = (0 until 12).map { index ->
            EpgTermLookup.Question(
                terms = listOf("away$index", "home$index"),
                abbreviationTerms = null,
                likeFallback = false,
            )
        }
        val results = lookup.rowsStaged(questions, 60)
        assertEquals(12, results.size)
        assertTrue("bounded concurrency must cap in-flight lookups at four", maxSeen.get() <= 4)
        assertTrue("the pool actually overlaps work", maxSeen.get() > 1)
    }
}
