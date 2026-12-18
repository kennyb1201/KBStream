package com.kennyb1201.kbstream.ui.home

import com.kennyb1201.kbstream.data.addon.MetaPreview
import com.kennyb1201.kbstream.data.tmdb.KidsPageStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure rules for kids built-in rails self-heal (spec 2026-12-18).
 */
class KidsRailSelfHealTest {

    @Test
    fun `answered empty page is legit-empty, not failure`() {
        val outcome = KidsRailClassifier.classify(
            key = "top_kids_movies",
            stats = KidsPageStats(raw = 0, pages = 1),
            kept = 0
        )
        assertTrue(outcome is KidsRailOutcome.LegitEmpty)
        assertEquals("legit-empty", outcome.outcome)
    }

    @Test
    fun `known above ceiling and known-unknown are legit-empty`() {
        val above = KidsRailClassifier.classify(
            key = "top_kids_movies",
            stats = KidsPageStats(
                raw = 20,
                certChecked = 20,
                certUnknown = 0,
                pages = 1
            ),
            kept = 0
        )
        assertTrue(above is KidsRailOutcome.LegitEmpty)

        val unknown = KidsRailClassifier.classify(
            key = "top_kids_movies",
            stats = KidsPageStats(
                raw = 20,
                certChecked = 20,
                certUnknown = 20,
                pages = 1
            ),
            kept = 0
        )
        assertTrue(unknown is KidsRailOutcome.LegitEmpty)
    }

    @Test
    fun `any cert failure with zero kept is fetch-failed`() {
        val outcome = KidsRailClassifier.classify(
            key = "top_kids_shows",
            stats = KidsPageStats(raw = 20, certFailed = 3, pages = 1),
            kept = 0
        )
        assertTrue(outcome is KidsRailOutcome.FetchFailed)
        assertEquals("cert", (outcome as KidsRailOutcome.FetchFailed).reason)
    }

    @Test
    fun `null page with zero kept is fetch-failed, and parked is named`() {
        val parked = KidsRailClassifier.classify(
            key = "new_kids_movies",
            stats = KidsPageStats(fetchFailed = true, parked = true, pages = 1),
            kept = 0
        )
        assertTrue(parked is KidsRailOutcome.FetchFailed)
        assertEquals("park", (parked as KidsRailOutcome.FetchFailed).reason)

        val fetch = KidsRailClassifier.classify(
            key = "new_kids_movies",
            stats = KidsPageStats(fetchFailed = true, pages = 1),
            kept = 0
        )
        assertTrue(fetch is KidsRailOutcome.FetchFailed)
        assertEquals("fetch", (fetch as KidsRailOutcome.FetchFailed).reason)
    }

    @Test
    fun `kept above zero with failures is built-partial`() {
        val outcome = KidsRailClassifier.classify(
            key = "trending_kids_movies",
            stats = KidsPageStats(
                raw = 20,
                kept = 5,
                certFailed = 2,
                pages = 1
            ),
            kept = 5
        )
        assertTrue(outcome is KidsRailOutcome.Built)
        assertTrue((outcome as KidsRailOutcome.Built).partial)
        assertEquals("partial", outcome.outcome)

        val clean = KidsRailClassifier.classify(
            key = "trending_kids_movies",
            stats = KidsPageStats(raw = 20, kept = 5, certChecked = 20, pages = 1),
            kept = 5
        )
        assertTrue(clean is KidsRailOutcome.Built)
        assertFalse((clean as KidsRailOutcome.Built).partial)
    }

    @Test
    fun `timeout and thrown classifications name their reason`() {
        val timeout = KidsRailClassifier.classify(
            key = "top_kids_movies",
            stats = KidsPageStats(timedOut = true, certFailed = 1, pages = 1),
            kept = 0
        )
        assertTrue(timeout is KidsRailOutcome.FetchFailed)
        assertEquals("timeout", (timeout as KidsRailOutcome.FetchFailed).reason)

        val thrown = KidsRailClassifier.classify(
            key = "top_kids_movies",
            stats = KidsPageStats(),
            kept = 0,
            thrown = true
        )
        assertTrue(thrown is KidsRailOutcome.FetchFailed)
    }

    @Test
    fun `hidden is its own outcome and not a failure`() {
        val hidden: KidsRailOutcome = KidsRailOutcome.Hidden("top_kids_movies")
        assertEquals("hidden", hidden.outcome)
        assertTrue(hidden !is KidsRailOutcome.FetchFailed)
    }

    // ── Retry policy ────────────────────────────────────────────────────────

    @Test
    fun `backoff runs fifteen to three hundred seconds and caps`() {
        assertEquals(15_000L, KidsRailRetryPolicy.backoffMs(0))
        assertEquals(30_000L, KidsRailRetryPolicy.backoffMs(1))
        assertEquals(60_000L, KidsRailRetryPolicy.backoffMs(2))
        assertEquals(120_000L, KidsRailRetryPolicy.backoffMs(3))
        assertEquals(300_000L, KidsRailRetryPolicy.backoffMs(4))
        assertEquals(300_000L, KidsRailRetryPolicy.backoffMs(9))
    }

    @Test
    fun `park delay dominates backoff and a parked failure keeps its step`() {
        assertEquals(
            "park end + 2s margin wins when it is later than the backoff",
            92_000L,
            KidsRailRetryPolicy.delayMs(attempt = 0, parked = true, parkRemainingMs = 90_000L)
        )
        assertEquals(
            "backoff still wins when the park is shorter",
            120_000L,
            KidsRailRetryPolicy.delayMs(attempt = 3, parked = true, parkRemainingMs = 5_000L)
        )
        assertEquals(15_000L, KidsRailRetryPolicy.delayMs(0, parked = false, parkRemainingMs = 99_000L))
        assertEquals(0, KidsRailRetryPolicy.nextAttempt(0, parkedFailure = true))
        assertEquals(1, KidsRailRetryPolicy.nextAttempt(0, parkedFailure = false))
    }

    @Test
    fun `legit-empty outcomes schedule no failure retry`() {
        val outcomes = listOf(
            KidsRailOutcome.Hidden("hidden_key"),
            KidsRailOutcome.LegitEmpty("top_kids_movies", KidsPageStats(pages = 1))
        )
        assertNull(
            KidsRailRetryPolicy.nextDelayFromOutcomes(
                outcomes = outcomes,
                attempt = 0,
                parked = false,
                parkRemainingMs = 0L
            )
        )
        val failed = listOf(
            KidsRailOutcome.FetchFailed(
                "top_kids_shows",
                KidsPageStats(fetchFailed = true, pages = 1),
                "fetch"
            )
        )
        assertEquals(
            15_000L,
            KidsRailRetryPolicy.nextDelayFromOutcomes(
                outcomes = failed,
                attempt = 0,
                parked = false,
                parkRemainingMs = 0L
            )
        )
    }

    // ── Snapshot hold merge ────────────────────────────────────────────────

    private fun rail(id: String, name: String = id) = Rail(
        addonName = "KBStream Kids Picks",
        catalogName = name,
        type = "movie",
        items = listOf(MetaPreview(id = "tmdb:$id", type = "movie", name = name)),
        catalogId = id,
        baseUrl = null,
        ranked = true
    )

    @Test
    fun `failed kids snapshot row is kept byte for byte and built row replaces`() {
        val oldMovies = rail("top_kids_movies", "Old Movies")
        val oldShows = rail("top_kids_shows", "Old Shows")
        val previous = listOf(oldMovies, oldShows)
        val freshShows = rail("top_kids_shows", "New Shows")
        val merged = KidsRailSnapshotMerge.merge(
            previous = previous,
            fresh = listOf(freshShows),
            failedKeys = setOf("top_kids_movies"),
            keyOf = { r -> r.catalogId.orEmpty() }
        )
        assertEquals(listOf(oldMovies, freshShows), merged)
    }

    @Test
    fun `legit-empty and hidden keys are dropped while failed key holds`() {
        val oldMovies = rail("top_kids_movies")
        val oldShows = rail("top_kids_shows")
        val oldTrending = rail("trending_kids_movies")
        val previous = listOf(oldMovies, oldShows, oldTrending)
        val merged = KidsRailSnapshotMerge.merge(
            previous = previous,
            fresh = emptyList(),
            failedKeys = setOf("top_kids_shows"),
            keyOf = { r -> r.catalogId.orEmpty() }
        )
        assertEquals(listOf(oldShows), merged)
    }

    @Test
    fun `no failed keys keeps today's full replace`() {
        val fresh = listOf(rail("top_kids_movies", "New"))
        val merged = KidsRailSnapshotMerge.merge(
            previous = listOf(rail("top_kids_movies", "Old")),
            fresh = fresh,
            failedKeys = emptySet(),
            keyOf = { r -> r.catalogId.orEmpty() }
        )
        assertEquals(fresh, merged)
    }

    @Test
    fun `snapshot scope separates strict ceilings`() {
        assertNotEquals(
            HomePinnedSnapshot.scopeOf("p1", kidsCeiling = true, ceiling = 3),
            HomePinnedSnapshot.scopeOf("p1", kidsCeiling = true, ceiling = 7)
        )
        assertNotEquals(
            HomePinnedSnapshot.scopeOf("p1", kidsCeiling = true, ceiling = 3),
            HomePinnedSnapshot.scopeOf("p2", kidsCeiling = true, ceiling = 3)
        )
    }

    // ── Diagnostics ────────────────────────────────────────────────────────

    @Test
    fun `diagnostics line names hidden rows and retry delay`() {
        val outcomes = listOf(
            KidsRailOutcome.FetchFailed(
                "top_kids_movies",
                KidsPageStats(
                    raw = 160,
                    kept = 0,
                    certFailed = 141,
                    certUnknown = 19,
                    parked = true,
                    fetchFailed = true,
                    pages = 8
                ),
                "park"
            ),
            KidsRailOutcome.Built(
                "top_kids_shows",
                KidsPageStats(raw = 20, kept = 4, pages = 1),
                partial = false
            )
        ) + (1..4).map { index ->
            KidsRailOutcome.Hidden("hidden_$index")
        }
        val line = KidsRailDiagnostics.format(
            ceiling = 3,
            attempt = 2,
            outcomes = outcomes,
            nextRetryInMs = 44_400L,
            reason = "park"
        )
        assertTrue(line.startsWith("kids.rails: profile=kids(ceil=3) attempt=2"))
        assertTrue(line.contains("visible=2 built=1 failed=1 hidden=4"))
        assertTrue(line.contains("nextRetryIn=45s reason=park"))
        assertTrue(line.contains("top_kids_movies[raw=160 kept=0 pages=8"))
        assertTrue(line.contains("certFail=141 certUnknown=19 parked=1 outcome=fetch-failed]"))
        assertTrue(line.contains("hidden_1[raw=0 kept=0 pages=0"))
        val lines = line.split('\n')
        assertTrue("one head line plus at most six query lines", lines.size <= 7)
    }

    @Test
    fun `diagnostics bounded to six query lines`() {
        val outcomes = (1..10).map { index ->
            KidsRailOutcome.Hidden("key_$index")
        }
        val lines = KidsRailDiagnostics.format(
            ceiling = 7,
            attempt = 1,
            outcomes = outcomes,
            nextRetryInMs = null,
            reason = null
        ).split('\n')
        assertEquals(7, lines.size)
        assertTrue(lines.first().contains("nextRetryIn=none"))
    }
}
