package com.kennyb1201.kbstream.data.bingecat

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The watched feed folded for the Upcoming rail (spec F2a, T2).
 *
 * The feed is "newest first, episodes grouped per show and local day", so one
 * show reaches the fold on several rows - one per day it was watched - and the
 * rail needs the UNION of their episodes: its caught-up test asks whether the
 * last AIRED episode is among them. What is pinned here is that union, the
 * identity the rest of the app keys by (IMDb first, `tmdb:<n>` after), and the
 * three things the fold refuses to guess: a movie row, a media object with no
 * usable id, and a play with no placeable season/number.
 */
class BingeCatWatchedSnapshotTest {

    private fun media(imdb: String? = null, tmdb: Int? = null) =
        BingeCatMedia(title = "A Show", year = 2024, ids = BingeCatIds(imdb = imdb, tmdb = tmdb))

    private fun play(season: Int?, number: Int?) =
        BingeCatHistoryEpisodeEntry(season = season, number = number, title = "E$number")

    private fun showRow(
        imdb: String? = null,
        tmdb: Int? = null,
        vararg plays: BingeCatHistoryEpisodeEntry
    ) = BingeCatHistoryItem(
        id = "row",
        kind = "episodes",
        type = "show",
        show = media(imdb = imdb, tmdb = tmdb),
        episodes = plays.toList()
    )

    @Test
    fun `rows for one show union their episodes, in the feed's own order`() {
        val snapshot = bingeCatWatchedSnapshot(
            listOf(
                showRow(imdb = "tt13111078", plays = arrayOf(play(4, 4))),
                showRow(tmdb = 235357, plays = arrayOf(play(2, 8))),
                showRow(imdb = "tt13111078", plays = arrayOf(play(4, 3), play(4, 4)))
            )
        )

        assertEquals(
            "two ids, two shows - a feed row keyed by TMDB is not the IMDb one",
            2,
            snapshot.shows.size
        )
        assertEquals("tt13111078", snapshot.shows[0].parentId)
        assertEquals(
            "the same episode on two days is one pair",
            setOf(4 to 4, 4 to 3),
            snapshot.shows[0].episodes
        )
        assertEquals("tmdb:235357", snapshot.shows[1].parentId)
    }

    @Test
    fun `a show is keyed by its IMDb id first, then tmdb`() {
        assertEquals(
            "IMDb wins when the row carries both - the id local history uses",
            "tt13111078",
            bingeCatShowKey(media(imdb = "tt13111078", tmdb = 235357))
        )
        assertEquals(
            "and the TMDB form is the fallback",
            "tmdb:235357",
            bingeCatShowKey(media(tmdb = 235357))
        )
        assertNull(
            "no id this app can resolve is not a show it can key",
            bingeCatShowKey(media())
        )
    }

    @Test
    fun `movies, unkeyable media and unplaceable plays prove nothing`() {
        val movie = BingeCatHistoryItem(
            id = "m",
            kind = "movie",
            type = "movie",
            movie = BingeCatMedia(title = "A Film", ids = BingeCatIds(imdb = "tt1")),
            episodes = emptyList()
        )

        val snapshot = bingeCatWatchedSnapshot(
            listOf(
                movie,
                // A show row the account watched, but with no id this app knows.
                showRow(plays = arrayOf(play(1, 1))),
                // An unplaceable play: the server sent no season, or no number.
                showRow(imdb = "tt9", plays = arrayOf(play(null, 3), play(2, null))),
                showRow(imdb = "tt10", plays = arrayOf(play(1, 2)))
            )
        )

        assertEquals(
            "only the show with a placeable play survives",
            1,
            snapshot.shows.size
        )
        assertEquals("tt10", snapshot.shows[0].parentId)
    }

    @Test
    fun `a feed with nothing watched folds to an empty snapshot`() {
        val snapshot = bingeCatWatchedSnapshot(emptyList())
        assertTrue("no rows, no shows - the rail simply has one source less", snapshot.shows.isEmpty())
    }

    // ── one show's plays, for the watched-state union (Slice A, X3c) ───────

    @Test
    fun `one show's episodes come back from the snapshot the leg already read`() {
        val snapshot = bingeCatWatchedSnapshot(
            listOf(
                showRow(imdb = "tt13111078", plays = arrayOf(play(4, 4))),
                showRow(tmdb = 235357, plays = arrayOf(play(2, 8))),
                showRow(imdb = "tt13111078", plays = arrayOf(play(4, 3)))
            )
        )

        assertEquals(
            "the show's plays are the union of its rows",
            setOf(4 to 4, 4 to 3),
            snapshot.watchedEpisodesFor(listOf("tt13111078"))
        )
        assertEquals(
            "and every id form the app keys by reaches the same show",
            setOf(2 to 8),
            snapshot.watchedEpisodesFor(listOf("235357", "tmdb:235357", "imdb:"))
        )
    }

    @Test
    fun `a key only matches the show it names`() {
        val snapshot = bingeCatWatchedSnapshot(
            listOf(
                showRow(imdb = "tt123", plays = arrayOf(play(1, 1))),
                showRow(imdb = "tt1234", plays = arrayOf(play(1, 2)))
            )
        )

        assertEquals(
            "tt123 must not pick up tt1234's plays",
            setOf(1 to 1),
            snapshot.watchedEpisodesFor(listOf("tt123"))
        )
        assertEquals(
            "a show the feed never mentions has nothing watched - the caller " +
                "tells 'no answer' from a null snapshot, not from this",
            emptySet<Pair<Int, Int>>(),
            snapshot.watchedEpisodesFor(listOf("tt999"))
        )
        assertEquals(
            "and no keys asks nothing",
            emptySet<Pair<Int, Int>>(),
            snapshot.watchedEpisodesFor(emptyList())
        )
    }

    @Test
    fun `a show the feed files under both id forms unions both`() {
        // The calendar asks with the show's own id AND the IMDb id it resolved
        // (keysFor), and the feed is free to have filed the same show under
        // either spelling on different rows - one row with ids.imdb, one with
        // only ids.tmdb. Both are the same show, so both rows' plays must come
        // back from the one call.
        val snapshot = bingeCatWatchedSnapshot(
            listOf(
                showRow(imdb = "tt777", plays = arrayOf(play(1, 1))),
                showRow(tmdb = 777, plays = arrayOf(play(1, 2)))
            )
        )

        assertEquals(
            "both filings of the show answer to the key pair the calendar sends",
            setOf(1 to 1, 1 to 2),
            snapshot.watchedEpisodesFor(listOf("tmdb:777", "tt777"))
        )
    }

    // ── the WALK that feeds the fold (spec 2026-11-30, F0-F3) ──────────────

    @Before
    fun resetMeter() {
        BingeCatLegMeter.resetForTest()
    }

    @After
    fun clearMeter() {
        BingeCatLegMeter.resetForTest()
    }

    private fun historyItem(id: String) = BingeCatHistoryItem(id = id, kind = "episodes", type = "show")

    private fun page(ids: List<String>, next: String?) =
        BingeCatHistoryFeed(activated = true, nextCursor = next, items = ids.map(::historyItem))

    private fun walk(maxPages: Int = 50) = BingeCatHistoryWalk(maxPages = maxPages)

    private fun meter(leg: String) = BingeCatLegMeter.countOf(leg)

    /**
     * Drives one walk, recording every cursor asked for and every delay waited.
     *
     * The field evidence these tests replay: two pastes 29 minutes apart on
     * 0.9.603 read `historyWalk=10 historyPages=297 historyCached=0` with
     * `last_error=429`. Every attempt walked ~30 pages, died on the rate limit,
     * stored nothing, and the next caller past the backoff started over from
     * page 0.
     */
    private fun BingeCatHistoryWalk.run(
        answers: List<BingeCatHistoryFeed?>,
        fetched: MutableList<String?> = mutableListOf(),
        delays: MutableList<Long> = mutableListOf(),
        parked: () -> Boolean = { false },
        onNullPage: () -> Unit = {},
        nowMs: Long = 1_000L,
        mappedId: Long = 7L,
        profileId: String? = "profile-1",
        token: String? = "token-a"
    ): BingeCatHistoryWalk.Outcome {
        val queue = ArrayDeque(answers)
        return runBlocking {
            walk(
                mappedId = mappedId,
                profileId = profileId,
                tokenFingerprint = token,
                nowMs = nowMs,
                fetchPage = { cursor ->
                    fetched += cursor
                    queue.removeFirstOrNull().also { answer ->
                        if (answer == null) onNullPage()
                    }
                },
                isParked = parked,
                delayFor = { delays += it }
            )
        }
    }

    // F1: a failed page is retried before the walk is abandoned

    @Test
    fun `a failed page is retried with the named delays and the walk completes`() {
        val walk = walk()
        val fetched = mutableListOf<String?>()
        val delays = mutableListOf<Long>()
        val outcome = walk.run(
            answers = listOf(
                page(listOf("a"), next = "c1"),
                null,
                page(listOf("b"), next = "c2"),
                page(listOf("c"), next = null)
            ),
            fetched = fetched,
            delays = delays
        )

        assertTrue("a flake must not void the walk", outcome is BingeCatHistoryWalk.Outcome.Complete)
        assertEquals(
            "one retry spent exactly one second, and the same cursor was asked again",
            listOf(null, "c1", "c1", "c2"),
            fetched
        )
        // The pause between pages is on this list too (2026-12-13): one 1.5s
        // wait before page 2 and one before page 3, in the order they happened.
        assertEquals(listOf(1_500L, 1_000L, 1_500L), delays)
        assertEquals(
            "one walk, four page requests, three landings",
            1,
            meter(BingeCatLegMeter.HISTORY_WALK)
        )
        assertEquals("only the pages that answered count", 3, meter(BingeCatLegMeter.HISTORY_PAGES))
        assertNull("a completed walk leaves no partial", walk.resume)
    }

    @Test
    fun `two retries then the page is abandoned, and the place is kept`() {
        val walk = walk()
        val fetched = mutableListOf<String?>()
        val delays = mutableListOf<Long>()
        val outcome = walk.run(
            answers = listOf(page(listOf("a"), next = "c1"), null, null, null),
            fetched = fetched,
            delays = delays
        )

        assertTrue(
            "three attempts and then the walk stops",
            outcome is BingeCatHistoryWalk.Outcome.Failed
        )
        assertEquals(
            "the page pause, then 1s and 2s, then stop",
            listOf(1_500L, 1_000L, 2_000L),
            delays
        )
        assertEquals(listOf(null, "c1", "c1", "c1"), fetched)
        assertEquals(1, meter(BingeCatLegMeter.HISTORY_WALK))
        assertEquals(1, meter(BingeCatLegMeter.HISTORY_PAGES))
        assertEquals("the partial holds the page that landed", 1, walk.resume?.items?.size)
        assertEquals("and the page that failed", "c1", walk.resume?.cursor)
    }

    @Test
    fun `no retry is spent into an armed read park`() {
        val walk = walk()
        val fetched = mutableListOf<String?>()
        val delays = mutableListOf<Long>()
        var parked = false
        val outcome = walk.run(
            answers = listOf(page(listOf("a"), next = "c1"), null, page(listOf("unused"), next = null)),
            fetched = fetched,
            delays = delays,
            parked = { parked },
            onNullPage = { parked = true }
        )

        assertTrue("a 429 stops the attempt", outcome is BingeCatHistoryWalk.Outcome.Failed)
        assertEquals("the failed page is asked once, never retried", listOf(null, "c1"), fetched)
        assertEquals(
            "only the pause before the second page - no retry is spent into a park",
            listOf(1_500L),
            delays
        )
    }

    // F2: a failed walk keeps its place

    @Test
    fun `the next attempt fetches only the pages it had not landed`() {
        val walk = walk()
        val first = walk.run(
            answers = listOf(page(listOf("a"), next = "c1"), page(listOf("b"), next = "c2"), null),
            parked = { true },
            nowMs = 1_000L
        )
        assertTrue(first is BingeCatHistoryWalk.Outcome.Failed)
        assertEquals(2, walk.resume?.items?.size)
        assertEquals("c2", walk.resume?.cursor)

        val fetched = mutableListOf<String?>()
        val second = walk.run(
            answers = listOf(page(listOf("c"), next = "c3"), page(listOf("d"), next = null)),
            fetched = fetched,
            nowMs = 2_000L
        )

        assertTrue(second is BingeCatHistoryWalk.Outcome.Complete)
        assertEquals(
            "the resumed walk starts at the page that did not answer, not page 0",
            listOf("c2", "c3"),
            fetched
        )
        assertEquals(
            "and its answer is the union of both attempts",
            listOf("a", "b", "c", "d"),
            (second as BingeCatHistoryWalk.Outcome.Complete).items.map { it.id }
        )
        assertEquals("two attempts, one walk each", 2, meter(BingeCatLegMeter.HISTORY_WALK))
        assertEquals("four pages landed across them", 4, meter(BingeCatLegMeter.HISTORY_PAGES))
        assertNull("the completed walk drops the partial", walk.resume)
    }

    @Test
    fun `a partial is resumed however long it was held`() {
        // 2026-12-10 (`d3debdec3`): the age limit on a resume is gone. A place
        // that belongs to this account, mapping and profile is always worth
        // finishing - the 2026-12-10 paste showed a 42-page walk thrown away by a
        // clock, and the tail it had already paid for fetched again from page 0.
        // This case used to pin the opposite, one cache window later.
        val walk = walk()
        walk.run(
            answers = listOf(page(listOf("a"), next = "c1"), null),
            parked = { true },
            nowMs = 1_000L
        )
        assertEquals("c1", walk.resume?.cursor)

        val fetched = mutableListOf<String?>()
        val outcome = walk.run(
            answers = listOf(page(listOf("b"), next = null)),
            fetched = fetched,
            nowMs = 1_000L + CACHE_TTL_MS
        )

        assertTrue(outcome is BingeCatHistoryWalk.Outcome.Complete)
        assertEquals(
            "an old partial is still this account's place to start",
            listOf("c1"),
            fetched
        )
        assertEquals(
            "and its answer is the union of both attempts",
            listOf("a", "b"),
            (outcome as BingeCatHistoryWalk.Outcome.Complete).items.map { it.id }
        )
    }

    @Test
    fun `a partial from another mapping, profile or token is not resumed`() {
        val walk = walk()

        fun prime() {
            walk.forget()
            walk.run(answers = listOf(page(listOf("a"), next = "c1"), null), parked = { true })
            assertEquals("c1", walk.resume?.cursor)
        }

        fun assertStartsClean(
            guard: String,
            run: (MutableList<String?>) -> BingeCatHistoryWalk.Outcome
        ) {
            prime()
            val fetched = mutableListOf<String?>()
            assertTrue(
                "$guard: the walk still completes",
                run(fetched) is BingeCatHistoryWalk.Outcome.Complete
            )
            assertEquals("$guard: from page 0, not the other record's cursor", listOf(null), fetched)
        }

        assertStartsClean("mapping") { fetched ->
            walk.run(
                answers = listOf(page(listOf("b"), next = null)),
                fetched = fetched,
                mappedId = 8L
            )
        }
        assertStartsClean("profile") { fetched ->
            walk.run(
                answers = listOf(page(listOf("b"), next = null)),
                fetched = fetched,
                profileId = "profile-2"
            )
        }
        assertStartsClean("token") { fetched ->
            walk.run(
                answers = listOf(page(listOf("b"), next = null)),
                fetched = fetched,
                token = "token-b"
            )
        }
    }

    @Test
    fun `a complete walk drops its place, so the next window starts from page one`() {
        val walk = walk()
        val first = walk.run(answers = listOf(page(listOf("a"), next = null)))
        assertTrue(first is BingeCatHistoryWalk.Outcome.Complete)
        assertNull(walk.resume)

        val fetched = mutableListOf<String?>()
        val second = walk.run(
            answers = listOf(page(listOf("a"), next = null)),
            fetched = fetched,
            nowMs = 2_000L
        )
        assertTrue(second is BingeCatHistoryWalk.Outcome.Complete)
        assertEquals(listOf(null), fetched)
    }

    // the ceiling and the stall: refused, never cached, still resumable

    @Test
    fun `the page ceiling is the logical walk's, so a resume cannot exceed it`() {
        val walk = walk(maxPages = 3)
        val first = walk.run(
            answers = listOf(
                page(listOf("a"), next = "c1"),
                page(listOf("b"), next = "c2"),
                page(listOf("c"), next = "c3")
            )
        )

        assertTrue(
            "a walk that never saw the end is refused",
            first is BingeCatHistoryWalk.Outcome.Truncated
        )
        assertEquals(3, walk.resume?.pagesFetched)
        assertEquals("c3", walk.resume?.cursor)

        val fetched = mutableListOf<String?>()
        val second = walk.run(
            answers = listOf(page(listOf("d"), next = null)),
            fetched = fetched,
            nowMs = 2_000L
        )
        assertTrue(second is BingeCatHistoryWalk.Outcome.Truncated)
        assertEquals("the budget carried over: no request is made", emptyList<String?>(), fetched)
        assertEquals("and the meter did not count a walk", 1, meter(BingeCatLegMeter.HISTORY_WALK))
        assertEquals(3, meter(BingeCatLegMeter.HISTORY_PAGES))
    }

    @Test
    fun `a stalled cursor keeps its pages and the next attempt re-asks that page`() {
        val walk = walk()
        val first = walk.run(
            answers = listOf(page(listOf("a"), next = "c1"), page(listOf("b"), next = "c1"))
        )

        assertTrue(first is BingeCatHistoryWalk.Outcome.Truncated)
        assertEquals(2, walk.resume?.items?.size)
        assertEquals("the cursor that did not move is the place", "c1", walk.resume?.cursor)

        val fetched = mutableListOf<String?>()
        val second = walk.run(
            answers = listOf(page(listOf("c"), next = null)),
            fetched = fetched,
            nowMs = 2_000L
        )
        assertTrue(second is BingeCatHistoryWalk.Outcome.Complete)
        assertEquals(listOf("c1"), fetched)
        assertEquals(
            "the re-asked page repeats its items, which the snapshot fold unions",
            3,
            (second as BingeCatHistoryWalk.Outcome.Complete).items.size
        )
    }

    // F3: one cache window

    @Test
    fun `the failure backoff is exactly one cache window`() {
        assertEquals(
            "a failed walk suppresses re-attempts for one cache window (F3)",
            30L * 60L * 1_000L,
            BingeCatRepository.FAILURE_BACKOFF_MS
        )
        assertEquals(BingeCatRepository.CACHE_TTL_MS, BingeCatRepository.FAILURE_BACKOFF_MS)
    }

    private companion object {
        /** One cache window, kept local so these tests need no Android class at runtime. */
        const val CACHE_TTL_MS = 30L * 60L * 1_000L
    }
}
