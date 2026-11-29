package com.kennyb1201.kbstream.ui.home

import com.kennyb1201.kbstream.data.bingecat.BingeCatWatchedShow
import com.kennyb1201.kbstream.data.bingecat.BingeCatWatchedSnapshot
import com.kennyb1201.kbstream.data.history.WatchHistoryEntity
import com.kennyb1201.kbstream.data.trakt.TraktShowWatch
import com.kennyb1201.kbstream.data.trakt.TraktWatchedSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Which shows the Upcoming rail asks TMDB about, for the two sources that do
 * not need Simkl: this profile's own completed watch history, and MDBList's
 * watched snapshot.
 *
 * The rail only advertises a caught-up show's next unaired episode, and a
 * caught-up show is on no other rail - so without these the rail would be empty
 * for a local-only or MDBList-only viewer. What is pinned here is the SELECTION
 * (one candidate per show, newest first, capped) and the evidence it hands the
 * caught-up rule: a candidate whose watched episodes are incomplete is a show
 * the rule will reject, but a candidate built from rows that name no episode, or
 * from a "started" show with no watched episodes, is a question that should
 * never have been asked.
 */
class UpcomingCaughtUpCandidatesTest {

    private fun row(
        id: String,
        parentId: String,
        season: Int?,
        episode: Int?,
        completedAt: Long,
        type: String = "series"
    ) = WatchHistoryEntity(
        id = id,
        parentId = parentId,
        type = type,
        name = parentId,
        poster = null,
        streamUrl = null,
        season = season,
        episode = episode,
        positionMs = 0L,
        durationMs = 1_000_000L,
        updatedAt = completedAt,
        isCompleted = true,
        completedAt = completedAt
    )

    // ── this profile's own history ──────────────────────────────────────

    @Test
    fun `one candidate per show, in the order the query returned them`() {
        // Rows arrive ordered by completion time (getCompletedSeriesRows), so
        // the candidates inherit that order and the cap trims the OLD end of a
        // long history - the same end the Continue Watching rail's local pass
        // trims, so the two halves of the rail agree about which shows matter most.
        val candidates = localCaughtUpCandidates(
            rows = listOf(
                row("e2", "tt1", 1, 2, completedAt = 300),
                row("e3", "tt2", 1, 1, completedAt = 200),
                row("e1", "tt1", 1, 1, completedAt = 100)
            ),
            max = 10
        )

        assertEquals(listOf("tt1", "tt2"), candidates.map { it.parentId })
    }

    @Test
    fun `every completed episode of a show is the evidence`() {
        val candidates = localCaughtUpCandidates(
            rows = listOf(
                row("e1", "tt1", 1, 1, completedAt = 100),
                row("e2", "tt1", 1, 2, completedAt = 200),
                row("e3", "tt1", 2, 1, completedAt = 300)
            ),
            max = 10
        )

        assertEquals(
            setOf(1 to 1, 1 to 2, 2 to 1),
            candidates.single().watchedEpisodes
        )
    }

    @Test
    fun `the cap keeps the newest shows`() {
        val candidates = localCaughtUpCandidates(
            rows = listOf(
                row("c", "tt3", 1, 1, completedAt = 30),
                row("b", "tt2", 1, 1, completedAt = 20),
                row("a", "tt1", 1, 1, completedAt = 10)
            ),
            max = 2
        )

        assertEquals(listOf("tt3", "tt2"), candidates.map { it.parentId })
    }

    @Test
    fun `a movie is never a caught-up candidate`() {
        // There is no next episode of a film to wait for.
        val candidates = localCaughtUpCandidates(
            rows = listOf(
                row("m", "tt9", null, null, completedAt = 10, type = "movie")
            ),
            max = 10
        )

        assertTrue(candidates.isEmpty())
    }

    @Test
    fun `a row that names no episode proves nothing`() {
        // Episode 0 is the sources' way of saying "no episode" (see
        // namedEpisodeNumber), and a row with no season cannot be placed in
        // the run of episodes the caught-up rule walks. Counting either as
        // watched would let a show read as caught up on evidence that does
        // not exist.
        val candidates = localCaughtUpCandidates(
            rows = listOf(
                row("a", "tt1", 1, 0, completedAt = 10),
                row("b", "tt2", null, 4, completedAt = 20),
                row("c", "tt2", 2, null, completedAt = 30)
            ),
            max = 10
        )

        assertTrue(candidates.isEmpty())
    }

    @Test
    fun `a row with no parent id is skipped`() {
        val candidates = localCaughtUpCandidates(
            rows = listOf(
                row("a", "   ", 1, 1, completedAt = 10),
                row("b", "tt2", 1, 1, completedAt = 20)
            ),
            max = 10
        )

        assertEquals(listOf("tt2"), candidates.map { it.parentId })
    }

    @Test
    fun `no room for candidates means no lookups`() {
        assertTrue(
            localCaughtUpCandidates(
                rows = listOf(row("a", "tt1", 1, 1, completedAt = 10)),
                max = 0
            ).isEmpty()
        )
    }

    // ── MDBList's snapshot ──────────────────────────────────────────────

    @Test
    fun `both id forms of a show are one candidate`() {
        // addKey writes an imdb key and a tmdb key for the same show, and both
        // are kept on purpose: dropping either would lose shows the tracker
        // knows by only one id. They are ONE show, though, so the leg hands the
        // rail one candidate - under the `tt` id, the identity local history
        // and Trakt already speak, so the merge can dedupe by string.
        // (Spec 2026-11-29: this used to be two candidates, which is what let
        // one show spend two of the cap's slots.)
        val candidates = mdbListCaughtUpCandidates(
            startedShowKeys = setOf("tt1234567", "tmdb:456"),
            episodeKeys = setOf(
                "tt1234567:1:1",
                "tt1234567:1:2",
                "tmdb:456:1:1",
                "tmdb:456:1:2"
            ),
            max = 10,
            aliases = mapOf("tmdb:456" to "tt1234567")
        )

        assertEquals(listOf("tt1234567"), candidates.map { it.parentId })
        assertEquals(setOf(1 to 1, 1 to 2), candidates.single().watchedEpisodes)
        assertTrue(candidates.single().fromTracker)
    }

    @Test
    fun `the cap counts shows, not the snapshot's key forms`() {
        // 15 dual-form shows are 30 keys. Under the old per-key counting the
        // first 25 keys were spent on barely a dozen shows; the cap is a bound
        // on SHOWS looked up, so all 15 are admitted.
        val showKeys = mutableSetOf<String>()
        val episodeKeys = mutableSetOf<String>()
        val aliases = mutableMapOf<String, String>()
        (1..15).forEach { n ->
            val imdb = "tt1000$n"
            showKeys += imdb
            showKeys += "tmdb:$n"
            episodeKeys += "$imdb:1:1"
            episodeKeys += "tmdb:$n:1:1"
            aliases["tmdb:$n"] = imdb
        }

        val candidates = mdbListCaughtUpCandidates(
            startedShowKeys = showKeys,
            episodeKeys = episodeKeys,
            max = 25,
            aliases = aliases
        )

        assertEquals("every show fits: the cap did not count key forms", 15, candidates.size)
        assertEquals(
            "one candidate per show, under its imdb id",
            15,
            candidates.map { it.parentId }.distinct().size
        )
        assertTrue(
            "and none of them is a `tmdb:` twin",
            candidates.all { it.parentId.startsWith("tt") }
        )
    }

    @Test
    fun `a cap of 25 admits 25 shows however many keys they have`() {
        val showKeys = mutableSetOf<String>()
        val episodeKeys = mutableSetOf<String>()
        val aliases = mutableMapOf<String, String>()
        (1..30).forEach { n ->
            val imdb = "tt2000$n"
            showKeys += imdb
            showKeys += "tmdb:$n"
            episodeKeys += "$imdb:1:1"
            episodeKeys += "tmdb:$n:1:1"
            aliases["tmdb:$n"] = imdb
        }

        val candidates = mdbListCaughtUpCandidates(
            startedShowKeys = showKeys,
            episodeKeys = episodeKeys,
            max = 25,
            aliases = aliases
        )

        assertEquals(25, candidates.size)
        assertEquals("25 slots buy 25 distinct shows", 25, candidates.map { it.parentId }.distinct().size)
    }

    @Test
    fun `both forms of a show local history proved are skipped before the cap`() {
        // The reported waste: every `tmdb:…` key sorts before every `tt…` key,
        // so the cap was spent on the tracks' `tmdb:` twins of shows the local
        // leg already covers - and an MDBList-only show sorting past that cut
        // never got a candidate. Known shows cost no slot now, so it does.
        val candidates = mdbListCaughtUpCandidates(
            startedShowKeys = setOf("tmdb:1", "tt0000001", "tmdb:2", "tt0000002", "tmdb:9"),
            episodeKeys = setOf(
                "tmdb:1:1:1",
                "tt0000001:1:1",
                "tmdb:2:1:1",
                "tt0000002:1:1",
                "tmdb:9:1:1"
            ),
            max = 2,
            aliases = mapOf("tmdb:1" to "tt0000001", "tmdb:2" to "tt0000002"),
            known = setOf("tt0000001")
        )

        assertEquals(
            "the known show is gone under BOTH ids, so the MDBList-only show fits",
            listOf("tt0000002", "tmdb:9"),
            candidates.map { it.parentId }
        )
    }

    @Test
    fun `a known identity in either direction covers its twin`() {
        // A local row keyed `tmdb:9` (a tracker-only profile can hold one) must
        // cover the leg's `tt` twin of the same show, not just its own spelling.
        val candidates = mdbListCaughtUpCandidates(
            startedShowKeys = setOf("tmdb:9", "tt0000009", "tmdb:9"),
            episodeKeys = setOf("tmdb:9:1:1", "tt0000009:1:1"),
            max = 5,
            aliases = mapOf("tmdb:9" to "tt0000009"),
            known = setOf("9")
        )

        assertTrue("the tmdb-keyed local row covers the show's tt form too", candidates.isEmpty())
    }

    @Test
    fun `the forms of one show union their episode pairs`() {
        // Each form can carry episodes the other does not (a partial download,
        // or an entry the tracker only ever filed under one id). The candidate
        // carries the union, which is strictly more evidence than either alone.
        val candidates = mdbListCaughtUpCandidates(
            startedShowKeys = setOf("tt100", "tmdb:5"),
            episodeKeys = setOf("tt100:1:1", "tmdb:5:1:2"),
            max = 10,
            aliases = mapOf("tmdb:5" to "tt100")
        )

        assertEquals(listOf("tt100"), candidates.map { it.parentId })
        assertEquals(setOf(1 to 1, 1 to 2), candidates.single().watchedEpisodes)
    }

    @Test
    fun `a tmdb-only show with no pairing is still one candidate`() {
        // No alias means the snapshot never saw both ids together, which is not
        // an error: the show is still a candidate under the id it has.
        val candidates = mdbListCaughtUpCandidates(
            startedShowKeys = setOf("tmdb:456"),
            episodeKeys = setOf("tmdb:456:1:1"),
            max = 10
        )

        assertEquals(listOf("tmdb:456"), candidates.map { it.parentId })
        assertEquals(setOf(1 to 1), candidates.single().watchedEpisodes)
    }

    @Test
    fun `a show id cannot swallow a longer one`() {
        // "tt123" must not collect "tt1234"'s episodes: the key is matched
        // with its colon attached.
        val candidates = mdbListCaughtUpCandidates(
            startedShowKeys = setOf("tt123"),
            episodeKeys = setOf("tt1234:1:1", "tt12345:2:3"),
            max = 10
        )

        assertTrue(candidates.isEmpty())
    }

    @Test
    fun `a started show with no watched episodes is skipped`() {
        // The snapshot's show list only proves the tracker has seen progress;
        // a show with no episode entries has no run to call caught up.
        val candidates = mdbListCaughtUpCandidates(
            startedShowKeys = setOf("tt1", "tt2"),
            episodeKeys = setOf("tt2:1:1"),
            max = 10
        )

        assertEquals(listOf("tt2"), candidates.map { it.parentId })
    }

    @Test
    fun `a zero-numbered episode key is ignored`() {
        val candidates = mdbListCaughtUpCandidates(
            startedShowKeys = setOf("tt1", "tt2"),
            episodeKeys = setOf("tt1:1:0", "tt2:0:5"),
            max = 10
        )

        assertTrue(candidates.isEmpty())
    }

    @Test
    fun `the mdb list cap bounds the work`() {
        val candidates = mdbListCaughtUpCandidates(
            startedShowKeys = setOf("tt1", "tt2", "tt3"),
            episodeKeys = setOf("tt1:1:1", "tt2:1:1", "tt3:1:1"),
            max = 2
        )

        assertEquals(2, candidates.size)
    }

    // ── Trakt: skip what earlier legs proved, BEFORE the cap ─────────────

    private fun traktRow(vararg idKeys: String, episodes: Set<Pair<Int, Int>> = setOf(1 to 1)) =
        TraktShowWatch(idKeys = idKeys.toSet(), episodes = episodes)

    @Test
    fun `a Trakt show local history already proved spends no slot`() {
        // The snapshot is most-recently-watched-first, and "most recent" is
        // also exactly the set local history most likely proves: without the
        // skip, the first 25 rows - all covered - spend the whole cap and the
        // Trakt-only shows at rows 26+ never become candidates.
        val rows = (1..30).map { n -> traktRow("tt$n", episodes = setOf(1 to n)) }
        val snapshot = TraktWatchedSnapshot(shows = rows)
        val known = (1..25).mapTo(mutableSetOf()) { "tt$it" }

        val withKnown = traktCaughtUpCandidates(snapshot, max = 25, known = known)
        assertEquals("only the Trakt-only shows are admitted", 5, withKnown.size)
        assertEquals(
            "and they are the ones past the old cut",
            (26..30).map { "tt$it" },
            withKnown.map { it.parentId }
        )

        val withoutKnown = traktCaughtUpCandidates(snapshot, max = 25)
        assertEquals("no skip: the cap fills with the 25 most recent", 25, withoutKnown.size)
        assertEquals(
            "which are exactly the covered ones",
            (1..25).map { "tt$it" },
            withoutKnown.map { it.parentId }
        )
    }

    @Test
    fun `a Trakt show is covered by any id form it carries, and by no unrelated one`() {
        val row = traktRow("tt100", "tmdb:200", "trakt:300", episodes = setOf(2 to 3))
        val snapshot = TraktWatchedSnapshot(shows = listOf(row))

        listOf("tt100", "200", "300").forEach { knownId ->
            assertTrue(
                "a local '$knownId' is the same show as this row",
                traktCaughtUpCandidates(snapshot, max = 25, known = setOf(knownId)).isEmpty()
            )
        }
        assertTrue(
            "and an unrelated local id covers nothing",
            traktCaughtUpCandidates(snapshot, max = 25, known = setOf("tt999")).size == 1
        )

        // The stated residual, pinned so the gap stays visible: pairing these
        // two needs a TMDB lookup, which is out of scope - the downstream
        // collapse is the backstop, never a duplicate card.
        val tmdbOnly = traktRow("tmdb:200", episodes = setOf(2 to 3))
        assertEquals(
            "an IMDb local id cannot meet a tmdb-only row without a lookup",
            1,
            traktCaughtUpCandidates(
                TraktWatchedSnapshot(shows = listOf(tmdbOnly)),
                max = 25,
                known = setOf("tt200")
            ).size
        )
    }

    @Test
    fun `two Trakt rows for one show spend one slot and union their episodes`() {
        val snapshot = TraktWatchedSnapshot(
            shows = listOf(
                traktRow("tt1", "tmdb:10", episodes = setOf(1 to 1)),
                traktRow("tt1", "tmdb:10", episodes = setOf(1 to 2)),
                traktRow("tt2", episodes = setOf(1 to 1))
            )
        )

        val out = traktCaughtUpCandidates(snapshot, max = 1)

        assertEquals("one show per slot, so the cap admits tt1 alone", 1, out.size)
        assertEquals("and it is the earliest in the snapshot's order", "tt1", out.single().parentId)
        assertEquals("the twin rows' evidence is unioned", setOf(1 to 1, 1 to 2), out.single().watchedEpisodes)
    }

    @Test
    fun `a Trakt row with no watched episode still costs no slot`() {
        val snapshot = TraktWatchedSnapshot(
            shows = listOf(
                traktRow("tt1", episodes = emptySet()),
                traktRow("tt2", episodes = setOf(1 to 1))
            )
        )

        assertEquals(
            "`started` is not `watched the aired run`",
            listOf("tt2"),
            traktCaughtUpCandidates(snapshot, max = 25).map { it.parentId }
        )
    }

    // ── BingeCat: same skip, ahead of the newest-first take ──────────────

    private fun bingeCatShow(parentId: String, episodes: Set<Pair<Int, Int>> = setOf(1 to 1)) =
        BingeCatWatchedShow(parentId = parentId, episodes = episodes)

    @Test
    fun `a BingeCat show local history already proved spends no slot`() {
        val snapshot = BingeCatWatchedSnapshot(
            (1..30).map { n -> bingeCatShow("tt$n", episodes = setOf(1 to n)) }
        )
        val known = (1..25).mapTo(mutableSetOf()) { "tt$it" }

        val out = bingeCatCaughtUpCandidates(snapshot, max = 25, known = known)

        assertEquals("the BingeCat-only shows are admitted", 5, out.size)
        assertEquals(
            "in the feed's own newest-first order",
            (26..30).map { "tt$it" },
            out.map { it.parentId }
        )
    }

    @Test
    fun `the BingeCat leg keeps its own rules`() {
        assertTrue(
            "no snapshot is no candidates",
            bingeCatCaughtUpCandidates(BingeCatWatchedSnapshot(emptyList()), max = 25).isEmpty()
        )
        assertEquals(
            "a show with no episode keys is skipped, not guessed at",
            listOf("tt2"),
            bingeCatCaughtUpCandidates(
                BingeCatWatchedSnapshot(
                    listOf(bingeCatShow("tt1", episodes = emptySet()), bingeCatShow("tt2"))
                ),
                max = 25
            ).map { it.parentId }
        )
        assertEquals(
            "and the cap still bounds the work",
            2,
            bingeCatCaughtUpCandidates(
                BingeCatWatchedSnapshot((1..10).map { n -> bingeCatShow("tt$n") }),
                max = 2
            ).size
        )
    }

    // ── the rail still draws one card for a show two trackers admit ──────

    @Test
    fun `a show two trackers admit merges to one candidate, and a tracker-only show survives`() {
        val local = localCaughtUpCandidates(
            rows = listOf(row("e1", "tt1", 1, 1, completedAt = 100)),
            max = 25
        )
        val trakt = traktCaughtUpCandidates(
            TraktWatchedSnapshot(
                shows = listOf(
                    traktRow("tt1", episodes = setOf(1 to 1)),
                    traktRow("tt9", episodes = setOf(1 to 1))
                )
            ),
            max = 25,
            known = upNextIdentities(local)
        )
        val bingecat = bingeCatCaughtUpCandidates(
            BingeCatWatchedSnapshot(
                listOf(bingeCatShow("tt1"), bingeCatShow("tt8"))
            ),
            max = 25,
            known = upNextIdentities(local + trakt)
        )

        assertEquals(
            "the covered show is skipped by both tracker legs",
            listOf("tt9"),
            trakt.map { it.parentId }
        )
        assertEquals(
            "and BingeCat skips what Trakt admitted, keeping its own",
            listOf("tt8"),
            bingecat.map { it.parentId }
        )

        val merged = mergeCaughtUpCandidates(local = local, trackers = trakt + bingecat)
        assertEquals(
            "one candidate per show after the merge, local first",
            listOf("tt1", "tt9", "tt8"),
            merged.map { it.parentId }
        )
    }
}
