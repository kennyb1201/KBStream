package com.kennyb1201.kbstream.data.bingecat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The favorites queue's arithmetic (spec 2026-11-29, audit G11).
 *
 * The gap these rules close: the thumbs' BingeCat leg threw its Boolean away, so
 * a failed add died with the process and a failed remove left the account holding
 * a favorites row the viewer had already taken back. The rules below are the ones
 * that make the queued replay safe: one entry per title per profile, a newer press
 * replaces an older one (carrying the attempt count, so a refused title cannot be
 * made immortal), the house backoff, and the house bounds.
 */
class BingeCatFavoritesQueueRulesTest {

    private fun entry(
        imdb: String? = "tt10986410",
        tmdb: Int? = null,
        mediaType: String = "tv",
        direction: BingeCatFavoriteDirection = BingeCatFavoriteDirection.ADD,
        profile: Long = 7L,
        queuedAt: Long = 1_000L,
        attempts: Int = 0
    ) = BingeCatPendingFavorite(
        mappedProfileId = profile,
        key = BingeCatFavoritesQueueRules.key(mediaType, imdb, tmdb),
        direction = direction.name,
        mediaType = mediaType,
        isMovie = mediaType !in setOf("tv", "series"),
        imdbId = imdb,
        tmdbId = tmdb,
        title = "The Gentlemen",
        queuedAtMs = queuedAt,
        attempts = attempts
    )

    // ── identity ────────────────────────────────────────────────────────

    @Test
    fun `the key is the media plus both id flavours, with a sentinel for absent`() {
        assertEquals("tv|tt10986410|-", BingeCatFavoritesQueueRules.key("tv", "tt10986410", null))
        assertEquals("movie|-|603", BingeCatFavoritesQueueRules.key("movie", null, 603))
        assertEquals(
            "case and padding cannot split one title",
            BingeCatFavoritesQueueRules.key("TV", " tt1 ", null),
            BingeCatFavoritesQueueRules.key("tv", "tt1", null)
        )
        assertNotEquals(
            "imdb '5' and tmdb 5 must not collide",
            BingeCatFavoritesQueueRules.key("tv", "5", null),
            BingeCatFavoritesQueueRules.key("tv", null, 5)
        )
    }

    @Test
    fun `the direction is not part of the identity`() {
        assertEquals(
            "an add and a remove for one title are one write with a newer answer",
            entry(direction = BingeCatFavoriteDirection.ADD).key,
            entry(direction = BingeCatFavoriteDirection.REMOVE).key
        )
    }

    // ── coalescing ──────────────────────────────────────────────────────

    @Test
    fun `a newer press replaces the pending one in place and carries the attempts`() {
        val pending = listOf(entry(attempts = 3))
        val incoming = entry(direction = BingeCatFavoriteDirection.REMOVE, queuedAt = 9_000L, attempts = 0)

        val coalesced = BingeCatFavoritesQueueRules.coalesce(pending, incoming, nowMs = 9_000L)

        assertEquals("one entry, not two", 1, coalesced.size)
        assertEquals(
            "the newer direction is what will be sent",
            BingeCatFavoriteDirection.REMOVE.name,
            coalesced[0].direction
        )
        assertEquals("the attempt count carries over, or a refused title is immortal", 3, coalesced[0].attempts)
        assertEquals("and the new press is due now, not behind the old backoff", 9_000L, coalesced[0].queuedAtMs)
    }

    @Test
    fun `a different title or profile is a separate entry`() {
        val pending = listOf(entry())
        assertEquals(
            "another show",
            2,
            BingeCatFavoritesQueueRules.coalesce(pending, entry(imdb = "tt222"), 1_000L).size
        )
        assertEquals(
            "another mapped profile",
            2,
            BingeCatFavoritesQueueRules.coalesce(pending, entry(profile = 8L), 1_000L).size
        )
    }

    // ── the house backoff ───────────────────────────────────────────────

    @Test
    fun `backoff is one, five, thirty, one-twenty and seven-twenty minutes`() {
        assertEquals(
            listOf(1L, 5L, 30L, 120L, 720L).map { it * 60_000L },
            BingeCatFavoritesQueueRules.BACKOFF_MS
        )
        assertEquals(1L * 60_000L, BingeCatFavoritesQueueRules.backoffFor(1))
        assertEquals(720L * 60_000L, BingeCatFavoritesQueueRules.backoffFor(5))
    }

    @Test
    fun `an untried entry is due at once, a tried one behind its wait`() {
        val fresh = entry(attempts = 0)
        assertEquals(0L, BingeCatFavoritesQueueRules.dueAt(fresh))
        assertTrue(BingeCatFavoritesQueueRules.isDue(fresh, nowMs = 0L))

        // Indexed by attempts ALREADY made, the house schedule: two failures wait
        // five minutes, three wait thirty.
        val twice = fresh.copy(attempts = 2, lastAttemptAt = 10_000L)
        assertEquals(10_000L + 5L * 60_000L, BingeCatFavoritesQueueRules.dueAt(twice))
        assertFalse(BingeCatFavoritesQueueRules.isDue(twice, nowMs = 10_000L + 4L * 60_000L))

        val thrice = fresh.copy(attempts = 3, lastAttemptAt = 10_000L)
        assertEquals(
            "the fourth attempt waits thirty minutes",
            10_000L + 30L * 60_000L,
            BingeCatFavoritesQueueRules.dueAt(thrice)
        )
        assertFalse(BingeCatFavoritesQueueRules.isDue(thrice, nowMs = 10_000L + 29L * 60_000L))
        assertTrue(BingeCatFavoritesQueueRules.isDue(thrice, nowMs = 10_000L + 30L * 60_000L))
    }

    @Test
    fun `five attempts then the drain drops it, never a sixth`() {
        var current = entry(attempts = 0)
        repeat(BingeCatFavoritesQueueRules.MAX_ATTEMPTS - 1) { index ->
            val next = BingeCatFavoritesQueueRules.afterFailure(current, 5_000L, "fail $index")
            assertTrue("attempt ${index + 1} may retry", next != null)
            current = next!!
        }
        assertEquals(4, current.attempts)
        assertFalse("four failures are not spent", BingeCatFavoritesQueueRules.isSpent(current))

        val fifth = BingeCatFavoritesQueueRules.afterFailure(current, 6_000L, "fail last")!!
        assertEquals(5, fifth.attempts)
        assertEquals("and the cap is five, not six", 5, BingeCatFavoritesQueueRules.MAX_ATTEMPTS)
        assertTrue(
            "a fifth failure spends the entry, so the next drain drops it instead of trying",
            BingeCatFavoritesQueueRules.isSpent(fifth)
        )
        assertNull(
            "and " + "afterFailure" + " on a spent entry drops it rather than counting a sixth",
            BingeCatFavoritesQueueRules.afterFailure(fifth, 7_000L, "fail sixth")
        )
    }

    @Test
    fun `a failure records its time and message`() {
        val failed = BingeCatFavoritesQueueRules.afterFailure(entry(), 42_000L, "network")!!
        assertEquals(1, failed.attempts)
        assertEquals(42_000L, failed.lastAttemptAt)
        assertEquals("network", failed.lastError)
    }

    // ── bounds ──────────────────────────────────────────────────────────

    @Test
    fun `the queue holds forty, keeping the newest, and drops week-old work`() {
        assertEquals(40, BingeCatFavoritesQueueRules.MAX_ENTRIES)
        assertEquals(7L * 24L * 60L * 60L * 1_000L, BingeCatFavoritesQueueRules.MAX_AGE_MS)

        val many = (1..45).map { index ->
            entry(imdb = "tt$index", queuedAt = index.toLong())
        }
        val capped = BingeCatFavoritesQueueRules.prune(many, nowMs = 1_000L)
        assertEquals(40, capped.size)
        assertEquals("the newest survive", "tt45", capped.last().imdbId)
        assertFalse("the oldest went", capped.any { it.imdbId == "tt1" })

        val stale = listOf(
            entry(imdb = "tt-old", queuedAt = 0L),
            entry(imdb = "tt-new", queuedAt = BingeCatFavoritesQueueRules.MAX_AGE_MS)
        )
        val pruned = BingeCatFavoritesQueueRules.prune(
            stale,
            nowMs = BingeCatFavoritesQueueRules.MAX_AGE_MS + 1L
        )
        assertEquals(
            "a week-old write is not replayed",
            listOf("tt-new"),
            pruned.map { it.imdbId }
        )
    }

    // ── what one profile may replay ─────────────────────────────────────

    @Test
    fun `only this profile's entries are usable, oldest first, and the rest are dropped`() {
        val entries = listOf(
            entry(imdb = "tt-late", profile = 7L, queuedAt = 3_000L),
            entry(imdb = "tt-other", profile = 8L, queuedAt = 1_000L),
            entry(imdb = "tt-early", profile = 7L, queuedAt = 2_000L)
        )
        val usable = BingeCatFavoritesQueueRules.usable(entries, mappedProfileId = 7L, nowMs = 4_000L)
        assertEquals(
            "another mapping's write is dropped, never replayed",
            listOf("tt-early", "tt-late"),
            usable.map { it.imdbId }
        )
    }

    @Test
    fun `an unknown stored direction reads as null rather than as an add`() {
        val unknown = entry().copy(direction = "SOMETHING_NEW")
        assertNull(unknown.directionOrNull)
        assertEquals(BingeCatFavoriteDirection.ADD, entry().directionOrNull)
        assertNull("an absent value is unknown, not an add", BingeCatFavoriteDirection.from(null))
    }
}
