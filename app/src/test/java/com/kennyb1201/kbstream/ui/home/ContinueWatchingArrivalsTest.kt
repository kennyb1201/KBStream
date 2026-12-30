package com.kennyb1201.kbstream.ui.home

import com.kennyb1201.kbstream.data.settings.ResumeAuthority
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Continue Watching's rail publishes as each tracker feed lands.
 *
 * The rail already put the local cards up first, but the enriched half waited
 * for ONE merged publish after every tracker had answered - so a slow tracker
 * held the whole enriched rail while its own cards were ready, and a tracker
 * that never answered held it for as long as the timeouts took.
 *
 * What these cases pin is the shape that replaces it: the local cards, then
 * each feed's cards the moment that feed answers, with the merged publish's
 * contents at the end whatever order they arrived in, no twins along the way,
 * the previous cards of a feed that has not answered still on screen, and the
 * dismissals plus the locally-finished filter applied to EVERY publish - not
 * only to the last one, where a dismissed card could flash back in.
 */
class ContinueWatchingArrivalsTest {

    private val local =
        localCard(parentId = "tt1", title = "Paused Show")

    private val simklCard =
        trackerCard(ResumeSource.SIMKL, parentId = "tt2", title = "Simkl Show")

    private val mdblistCard =
        trackerCard(ResumeSource.MDBLIST, parentId = "tt3", title = "Mdblist Show")

    private val traktCard =
        trackerCard(ResumeSource.TRAKT, parentId = "tt4", title = "Trakt Show")

    // ── T2: incremental publishes, merged contents ─────────────────────────

    @Test
    fun `the rail grows feed by feed and lands on the merged publish's contents`() =
        runBlocking {

            val published = mutableListOf<List<UpNextItem>>()

            val arrivals =
                arrivals(published = published, localCards = listOf(local))

            arrivals.publishLocal()

            assertEquals(
                "the local cards are first on screen, on their own",
                listOf("Paused Show"),
                titles(published.single())
            )

            arrivals.arrive(TrackerFeed.SIMKL, listOf(simklCard))

            assertEquals(
                "Simkl's cards land beside the local ones, not instead of them",
                dedupeAndSortUpNext(
                    listOf(local, simklCard),
                    ResumeAuthority.DEFAULT
                ),
                published.last()
            )
            assertTrue(
                "and the local card that was already up is still there",
                published.last().contains(local)
            )

            // Trakt answers before MDBList here on purpose: the merge order is
            // the feeds' own, so arrival order must not decide the contents.
            arrivals.arrive(TrackerFeed.TRAKT, listOf(traktCard))
            arrivals.arrive(TrackerFeed.MDBLIST, listOf(mdblistCard))

            assertEquals(
                "the last publish is the merged publish's contents",
                dedupeAndSortUpNext(
                    listOf(local, simklCard, mdblistCard, traktCard),
                    ResumeAuthority.DEFAULT
                ),
                published.last()
            )

            assertEquals(
                "one publish per arrival, plus the local one",
                4,
                published.size
            )

            published.forEachIndexed { step, items ->
                assertOneCardPerShow(items, "publish #${step + 1}")
            }
        }

    @Test
    fun `a show two feeds both carry is one card, whichever landed first`() =
        runBlocking {

            // The commonest twin there is: the viewer has a resume row, and a
            // tracker also reports the show. The rail must never grow a second
            // card for it, in either arrival order.
            val fromSimkl = trackerCard(ResumeSource.SIMKL, "tt1", "Paused Show")
            val fromTrakt = trackerCard(ResumeSource.TRAKT, "tt1", "Paused Show")

            val published = mutableListOf<List<UpNextItem>>()

            val arrivals =
                arrivals(published = published, localCards = listOf(local))

            arrivals.publishLocal()
            arrivals.arrive(TrackerFeed.TRAKT, listOf(fromTrakt))
            arrivals.arrive(TrackerFeed.SIMKL, listOf(fromSimkl))

            assertEquals(
                "the local card wins the title it already occupies",
                listOf("Paused Show"),
                titles(published.last())
            )

            published.forEachIndexed { step, items ->
                assertOneCardPerShow(items, "publish #${step + 1}")
            }
        }

    // ── T3: a feed that has not answered keeps its cards ───────────────────

    @Test
    fun `a tracker that has not answered keeps its cards, and a fresh answer replaces them`() =
        runBlocking {

            // What was on the rail before this pass: two cards from Simkl, one
            // of which the fresh answer will still carry.
            val unseen = trackerCard(ResumeSource.SIMKL, "tt8", "Still Unseen")
            val refreshed = trackerCard(ResumeSource.SIMKL, "tt9", "Just Refreshed")

            val published = mutableListOf<List<UpNextItem>>()

            val arrivals =
                arrivals(
                    published = published,
                    localCards = listOf(local),
                    previousTrackerCards = listOf(unseen, refreshed)
                )

            arrivals.publishLocal()

            assertTrue(
                "the cards already on the rail survive the local-first publish",
                titles(published.last()).containsAll(listOf("Still Unseen", "Just Refreshed"))
            )

            arrivals.arrive(TrackerFeed.TRAKT, listOf(traktCard))

            assertTrue(
                "and they survive another feed landing while Simkl has not " +
                    "answered yet - an unanswered feed is never emptied",
                titles(published.last())
                    .containsAll(listOf("Still Unseen", "Just Refreshed", "Trakt Show"))
            )

            val fresh =
                trackerCard(ResumeSource.SIMKL, "tt9", "Just Refreshed", episode = 6)

            arrivals.arrive(TrackerFeed.SIMKL, listOf(fresh))

            assertFalse(
                "a fresh answer replaces the feed's cards, so a show it no longer " +
                    "carries is gone",
                titles(published.last()).contains("Still Unseen")
            )
            val carrying = findCards(published.last(), fresh)
            assertEquals(
                "and the show it still carries appears ONCE, as the fresh card",
                1,
                carrying.size
            )
            assertEquals(
                "the fresh card is the one on screen",
                fresh,
                carrying.single()
            )
        }

    // ── T4: the filters run on every publish ───────────────────────────────

    @Test
    fun `dismissals and the locally-finished filter run on every publish`() =
        runBlocking {

            val dismissed =
                trackerCard(ResumeSource.SIMKL, "tt5", "Dismissed Show")
            val finished =
                trackerCard(ResumeSource.MDBLIST, "tt6", "Finished Show")
            val kept =
                trackerCard(ResumeSource.SIMKL, "tt7", "Kept Show")

            val published = mutableListOf<List<UpNextItem>>()

            var dismissalsRun = 0
            var finishedFiltersRun = 0

            val arrivals =
                ContinueWatchingArrivals(
                    localCards = listOf(local),
                    resumeAuthority = ResumeAuthority.DEFAULT,
                    previousTrackerCards = emptyList(),
                    locallyFinished = { items ->
                        finishedFiltersRun += 1
                        items.filterNot { it.title == "Finished Show" }
                    },
                    dismiss = { items ->
                        dismissalsRun += 1
                        items.filterNot { it.title == "Dismissed Show" }
                    },
                    // Spec 2026-12-11, F3: the sink now says WHICH leg
                    // published; the contents are what this test is about, so
                    // the coalescing window is off here.
                    publish = { items, _ -> published += items },
                    coalesceMs = 0L
                )

            arrivals.publishLocal()
            arrivals.arrive(TrackerFeed.SIMKL, listOf(dismissed, finished, kept))
            arrivals.arrive(TrackerFeed.TRAKT, listOf(traktCard))

            assertEquals(
                "both filters ran once per publish, the local one included",
                published.size,
                dismissalsRun
            )
            assertEquals(
                published.size,
                finishedFiltersRun
            )

            published.forEachIndexed { step, items ->
                assertFalse(
                    "a dismissed title must never appear, not even briefly " +
                        "(publish #${step + 1})",
                    titles(items).contains("Dismissed Show")
                )
                assertFalse(
                    "nor a tracker card for a locally finished show " +
                        "(publish #${step + 1})",
                    titles(items).contains("Finished Show")
                )
            }

            assertTrue(
                "the rest of the tracker's cards still landed",
                titles(published.last()).contains("Kept Show")
            )
        }

    // ── T5: the BingeCat slot and per-feed seeding (Slice A, X5b) ─────────

    @Test
    fun `a feed is seeded with its own previous cards, not another feed's slot`() =
        runBlocking {

            // What is on screen from the last pass, one card per tracker.
            val previousSimkl = trackerCard(ResumeSource.SIMKL, "tt20", "Previous Simkl")
            val previousTrakt = trackerCard(ResumeSource.TRAKT, "tt21", "Previous Trakt")
            val previousBingeCat =
                trackerCard(ResumeSource.BINGECAT, "tt22", "Previous BingeCat")

            val published = mutableListOf<List<UpNextItem>>()

            val arrivals =
                arrivals(
                    published = published,
                    localCards = listOf(local),
                    previousTrackerCards =
                        listOf(previousSimkl, previousTrakt, previousBingeCat)
                )

            arrivals.publishLocal()

            assertTrue(
                "every feed's cards survive the local-first publish, including " +
                    "the newest feed's - a slot seeded with nothing flashes its " +
                    "cards out until that feed answers",
                titles(published.last()).containsAll(
                    listOf("Previous Simkl", "Previous Trakt", "Previous BingeCat")
                )
            )

            // One feed answers with a fresh card. Nothing else may move: an
            // unanswered feed keeps its own cards exactly where they were.
            arrivals.arrive(
                TrackerFeed.SIMKL,
                listOf(trackerCard(ResumeSource.SIMKL, "tt23", "Fresh Simkl"))
            )

            val afterSimkl = titles(published.last())
            assertTrue("the fresh Simkl answer replaced Simkl's cards", afterSimkl.contains("Fresh Simkl"))
            assertFalse("including the one it no longer carries", afterSimkl.contains("Previous Simkl"))
            assertTrue(
                "and the other feeds' previous cards are untouched",
                afterSimkl.containsAll(listOf("Previous Trakt", "Previous BingeCat"))
            )
        }

    @Test
    fun `BingeCat merges last, so the older feeds keep their precedence`() =
        runBlocking {

            val published = mutableListOf<List<UpNextItem>>()
            val arrivals = arrivals(published = published, localCards = emptyList())

            // The same show from two trackers, BingeCat answering FIRST.
            val bingeCatTwin =
                trackerCard(ResumeSource.BINGECAT, "tt30", "Shared Show", episode = 4)
            val simklTwin =
                trackerCard(ResumeSource.SIMKL, "tt30", "Shared Show", episode = 4)

            arrivals.arrive(TrackerFeed.BINGECAT, listOf(bingeCatTwin))
            arrivals.arrive(TrackerFeed.SIMKL, listOf(simklTwin))

            val twins = findCards(published.last(), simklTwin)
            assertEquals(
                "one card for the show",
                1,
                twins.size
            )
            assertEquals(
                "and it is the Simkl one: the merge order, not the arrival order, " +
                    "keeps the precedence the feeds had before BingeCat existed",
                simklTwin,
                twins.single()
            )
        }

    @Test
    fun `Trakt's two halves arrive in one slot, and one answer replaces both`() =
        runBlocking {

            val published = mutableListOf<List<UpNextItem>>()
            val arrivals = arrivals(published = published, localCards = emptyList())

            val paused =
                trackerCard(ResumeSource.TRAKT, "tt40", "Paused On Trakt", episode = 2)
            val next =
                trackerCard(ResumeSource.TRAKT, "tt41", "Next On Trakt", episode = 7)

            // What the merge does for a Success: ONE arrive carrying both.
            arrivals.arrive(TrackerFeed.TRAKT, listOf(paused, next))

            assertEquals(
                "both halves are on the rail from a single Trakt arrival",
                listOf("Paused On Trakt", "Next On Trakt").sorted(),
                titles(published.last()).sorted()
            )

            // The next pass answers with the next-episode half only: the whole
            // slot is replaced, so the paused card the session feed dropped is
            // gone rather than lingering beside the fresh answer.
            val refreshed =
                trackerCard(ResumeSource.TRAKT, "tt41", "Next On Trakt", episode = 8)
            arrivals.arrive(TrackerFeed.TRAKT, listOf(refreshed))

            assertEquals(
                "one Trakt slot: the fresh answer is all of it",
                listOf("Next On Trakt"),
                titles(published.last())
            )
            assertEquals(
                "and it is the refreshed card",
                8,
                published.last().single().episode
            )
        }

    // ── T6: the local advance slot (spec 2026-11-28, F1) ─────────────────────

    @Test
    fun `the rail's local advance cards survive the first publish`() =
        runBlocking {

            val southPark = advanceCard("tt9", "South Park", episode = 6)
            val bradleyWalsh = advanceCard("tt10", "Bradley Walsh", episode = 4)

            val published = mutableListOf<List<UpNextItem>>()

            val arrivals =
                arrivals(
                    published = published,
                    localCards = listOf(local),
                    previousTrackerCards = listOf(southPark, bradleyWalsh)
                )

            assertEquals(
                "the carry had both advance cards",
                2,
                arrivals.localAdvanceSeededCount
            )

            arrivals.publishLocal()

            assertEquals(
                "the first publish is the resume card PLUS the carried advance cards, " +
                    "not the resume card alone",
                listOf("Paused Show", "South Park", "Bradley Walsh").sorted(),
                titles(published.single()).sorted()
            )
        }

    @Test
    fun `a show the rail carries and a feed also knows is one card, the same one either way`() =
        runBlocking {

            // What the slot must not change is the merge: the `nextup:` card sits
            // in the local half, before the tracker cards, so it competes with its
            // twin in the same position the fresh cards compete in. The same
            // inputs therefore produce the same card and the same contents,
            // whether the advance card was carried in or handed over by the walk.
            val simklTwin =
                trackerCard(ResumeSource.SIMKL, "tt9", "South Park", episode = 6)
            val advance = advanceCard("tt9", "South Park", episode = 6)

            // Carried: the previous rail's card rides the slot.
            val carried = mutableListOf<List<UpNextItem>>()
            arrivals(
                published = carried,
                localCards = listOf(local),
                previousTrackerCards = listOf(advance)
            ).apply {
                publishLocal()
                arrive(TrackerFeed.SIMKL, listOf(simklTwin))
            }

            // Fresh: the walk's own answer in the local slice, no carry at all.
            val fresh = mutableListOf<List<UpNextItem>>()
            arrivals(
                published = fresh,
                localCards = listOf(local)
            ).apply {
                publishLocalCards(listOf(local, advance))
                arrive(TrackerFeed.SIMKL, listOf(simklTwin))
            }

            assertEquals(
                "one card for the show, whether the advance card was carried or fresh",
                1,
                findCards(fresh.last(), advance).size
            )
            assertEquals(
                "and the slot's card lands in exactly the fresh card's place",
                fresh.last(),
                carried.last()
            )
        }

    @Test
    fun `the walk's answer replaces the slot wholesale, and an empty one clears it`() =
        runBlocking {

            val refreshed = advanceCard("tt9", "South Park", episode = 7)
            val dropped = advanceCard("tt10", "Bradley Walsh", episode = 4)

            val published = mutableListOf<List<UpNextItem>>()

            val arrivals =
                arrivals(
                    published = published,
                    localCards = listOf(local),
                    previousTrackerCards = listOf(
                        advanceCard("tt9", "South Park", episode = 6),
                        dropped
                    )
                )

            arrivals.publishLocal()
            arrivals.arriveLocalAdvance(listOf(refreshed))

            assertEquals(
                "the show the walk no longer returns is gone rather than kept forever",
                listOf("Paused Show", "South Park").sorted(),
                titles(published.last()).sorted()
            )
            assertEquals(
                "and the one it does return is the fresh card, not the carried version",
                7,
                published.last().single { it.title == "South Park" }.episode
            )

            arrivals.arriveLocalAdvance(emptyList())

            assertEquals(
                "an answer of nothing is an answer: the slot is cleared",
                listOf("Paused Show"),
                titles(published.last()).sorted()
            )
        }

    @Test
    fun `a local card that is not an advance card still falls out of the seed`() =
        runBlocking {

            // The init rule this slot carves its exception into: a LOCAL card
            // that is not a `nextup:` card belongs to no feed and is not carried.
            val orphan = localCard(parentId = "tt11", title = "Orphan Local")
            val advance = advanceCard("tt9", "South Park", episode = 6)

            val published = mutableListOf<List<UpNextItem>>()

            val arrivals =
                arrivals(
                    published = published,
                    localCards = listOf(local),
                    previousTrackerCards = listOf(orphan, advance)
                )

            arrivals.publishLocal()

            assertEquals(
                "only the advance card is carried, and only into its own slot",
                1,
                arrivals.localAdvanceSeededCount
            )
            assertFalse(
                titles(published.single()).contains("Orphan Local")
            )
            assertTrue(
                titles(published.single()).contains("South Park")
            )
        }

    @Test
    fun `the local-slice publishes leave the slot alone`() =
        runBlocking {

            val advance = advanceCard("tt9", "South Park", episode = 6)
            val secondResume =
                localCard(parentId = "tt12", title = "Another Resume")

            val published = mutableListOf<List<UpNextItem>>()

            val arrivals =
                arrivals(
                    published = published,
                    localCards = listOf(local),
                    previousTrackerCards = listOf(advance)
                )

            arrivals.publishLocal()

            // The pass publishing its resume slices while the walk is still
            // running is exactly the window the cards used to vanish in.
            arrivals.publishLocalCards(listOf(local, secondResume))

            assertEquals(
                "the resume slice replaced the resume cards only",
                listOf("Another Resume", "Paused Show", "South Park").sorted(),
                titles(published.last()).sorted()
            )
            val carriedThrough =
                published.last().single { card -> card.title == "South Park" }

            assertEquals(
                "and the carried advance card is still the carried one",
                advance.episode,
                carriedThrough.episode
            )
            assertTrue(
                "still marked provisional while the walk is in flight (spec " +
                    "2026-12-10, F1)",
                carriedThrough.advanceProvisional
            )
        }

    @Test
    fun `a tracker arrival does not touch the slot`() =
        runBlocking {

            val advance = advanceCard("tt9", "South Park", episode = 6)

            val published = mutableListOf<List<UpNextItem>>()

            val arrivals =
                arrivals(
                    published = published,
                    localCards = listOf(local),
                    previousTrackerCards = listOf(advance)
                )

            arrivals.publishLocal()
            arrivals.arrive(TrackerFeed.SIMKL, listOf(simklCard))
            arrivals.arrive(TrackerFeed.TRAKT, listOf(traktCard))

            assertEquals(
                "the feeds land beside the advance cards, never instead of them",
                listOf("Paused Show", "Simkl Show", "Trakt Show", "South Park").sorted(),
                titles(published.last()).sorted()
            )
        }

    // ── T7: the carried advance cards are provisional (spec 2026-12-10) ───

    @Test
    fun `the slot's seeded cards carry the provisional mark, and the walk's answer clears it`() =
        runBlocking {

            val carried = advanceCard("tt9", "South Park", episode = 6)
            val published = mutableListOf<List<UpNextItem>>()

            val arrivals =
                arrivals(
                    published = published,
                    localCards = listOf(local),
                    previousTrackerCards = listOf(carried)
                )

            assertEquals(
                "the build counts what it carried into the wait",
                1,
                arrivals.localAdvanceProvisionalCount
            )

            arrivals.publishLocal()

            assertTrue(
                "the carried card paints FIRST - and wears the mark the publish " +
                    "path's evidence gate reads",
                published.single().single { it.title == "South Park" }.advanceProvisional
            )

            arrivals.arriveLocalAdvance(listOf(advanceCard("tt9", "South Park", episode = 6)))

            assertFalse(
                "the walk's own answer is not provisional, so a fresh card is never " +
                    "held by the gate",
                published.last().single { it.title == "South Park" }.advanceProvisional
            )
        }

    // ── Profile-switch seed (spec 2026-11-29, F2) ─────────────────────────

    /**
     * A pass resolved for a DIFFERENT profile is handed `emptyList()` (the
     * ViewModel's job - see CwProfileSwitchSeedContractTest), and what that buys
     * is this end state: the rail carries the local cards alone, and a feed that
     * never calls [ContinueWatchingArrivals.arrive] leaves nothing behind,
     * because there was nothing to preserve.
     *
     * The same-profile carryover this must not disturb - a seeded card surviving
     * until its own feed answers - is the neighbouring case above; the seed
     * itself is unchanged, only its input is gated.
     */
    @Test
    fun `an empty seed is local-only, and an unanswered feed leaves nothing behind`() =
        runBlocking {

            val published = mutableListOf<List<UpNextItem>>()

            val arrivals =
                arrivals(
                    published = published,
                    localCards = listOf(local),
                    previousTrackerCards = emptyList()
                )

            assertEquals(
                "nothing was carried into the advance slot either",
                0,
                arrivals.localAdvanceSeededCount
            )

            arrivals.publishLocal()

            assertEquals(
                "the local cards stand alone",
                listOf("Paused Show"),
                titles(published.single())
            )

            // Another local slice lands while no tracker has answered.
            arrivals.publishLocalCards(listOf(local))

            assertEquals(
                "and no outgoing profile's card can surface from a feed that never answered",
                listOf("Paused Show"),
                titles(published.last())
            )
        }

    // ── the oracle is production's grouping (spec 2026-11-30, audit H3) ────

    /**
     * Two shows that share nothing but their name.
     *
     * Production groups a card with no parent id by its TMDB id, so these are
     * two shows and the rail keeps two cards. The test-only oracle these cases
     * replace (a deleted `showDedupeKey`, keyed by parent id with a TITLE
     * fallback) called them one show - which meant the old uniqueness assertions
     * could not see the rail was right, and would have failed if the grouping
     * had ever merged them.
     */
    @Test
    fun `two shows that only share a name are two cards`() =
        runBlocking {

            val remake =
                localCard(parentId = null, title = "Ghostbusters", tmdbId = 6_201)
            val original =
                localCard(parentId = null, title = "Ghostbusters", tmdbId = 6_202)

            val published = mutableListOf<List<UpNextItem>>()

            arrivals(published = published, localCards = listOf(remake, original))
                .publishLocal()

            assertEquals(
                "the two really do share the name the old oracle keyed on",
                upNextTitleKey(remake),
                upNextTitleKey(original)
            )
            assertEquals(
                "and production keeps them apart: a different TMDB id is a different show",
                2,
                published.last().size
            )
            assertOneCardPerShow(published.last(), "publish #1")
        }

    /**
     * One show under two id flavors, wearing different names.
     *
     * The shared TMDB id is the show-level key production clusters by, so these
     * are one card. "One show, two id flavors" is the case the strict grouping
     * exists for, and the single-key oracle keyed each card by its OWN parent id
     * - so it called this pair two shows, the opposite of the error above, and
     * every uniqueness assertion here was blind to a duplicate it could have
     * produced.
     */
    @Test
    fun `one show under two id flavors is one card`() =
        runBlocking {

            val seriesLeg =
                localCard("tt0108", "Ghostbusters (series)", tmdbId = 4_654)
            val movieLeg =
                localCard("tt0087332", "Ghostbusters", tmdbId = 4_654)

            val published = mutableListOf<List<UpNextItem>>()

            arrivals(published = published, localCards = listOf(seriesLeg, movieLeg))
                .publishLocal()

            assertTrue(
                "they meet on the TMDB id even though names and parent ids differ",
                (upNextGroupingKeys(seriesLeg) intersect upNextGroupingKeys(movieLeg))
                    .isNotEmpty()
            )
            assertTrue(
                "while the old oracle's single key disagreed - which is why it saw two shows",
                upNextShowKey(seriesLeg) != upNextShowKey(movieLeg)
            )
            assertEquals(
                "production keeps them as one card",
                1,
                published.last().size
            )
            assertEquals(
                "and the survivor is found through either id flavor",
                1,
                findCards(published.last(), movieLeg).size
            )
            assertOneCardPerShow(published.last(), "publish #1")
        }

    // ── helpers ────────────────────────────────────────────────────────────

    /**
     * No two published cards may be the same show.
     *
     * The oracle is production's own: [upNextGroupingKeys] is exactly what
     * `dedupeAndSortUpNext` hands `clusterByIdentityKeys`, so "one card per show"
     * here means what it means on the rail. It is a PAIRWISE-DISJOINT check over
     * the key SETS - a card carries several keys, so counting distinct keys
     * across the list would over-count cards and pass a rail holding a duplicate.
     */
    private fun assertOneCardPerShow(items: List<UpNextItem>, label: String) {
        val keys = items.map { upNextGroupingKeys(it) }
        keys.indices.forEach { left ->
            ((left + 1) until keys.size).forEach { right ->
                val shared = keys[left] intersect keys[right]
                assertTrue(
                    "$label: cards #${left + 1} and #${right + 1} are one show - they " +
                        "share $shared, so the rail may keep only one of them",
                    shared.isEmpty()
                )
            }
        }
    }

    /**
     * The published cards that still carry [probe]'s show.
     *
     * Matched on the same grouping keys production clusters by, so a card is
     * found through the id flavor it happens to carry: a `tmdb:` card and its
     * `tt` twin are one show, and two cards that merely share a name are not.
     */
    private fun findCards(items: List<UpNextItem>, probe: UpNextItem): List<UpNextItem> {
        val probeKeys = upNextGroupingKeys(probe)
        return items.filter { card -> upNextGroupingKeys(card).any { it in probeKeys } }
    }

    private fun arrivals(
        published: MutableList<List<UpNextItem>>,
        localCards: List<UpNextItem>,
        previousTrackerCards: List<UpNextItem> = emptyList()
    ) = ContinueWatchingArrivals(
        localCards = localCards,
        resumeAuthority = ResumeAuthority.DEFAULT,
        previousTrackerCards = previousTrackerCards,
        locallyFinished = { items -> items },
        dismiss = { items -> items },
        publish = { items, _ -> published += items },
        coalesceMs = 0L
    )

    private fun titles(items: List<UpNextItem>): List<String> =
        items.map { it.title }

    /**
     * A local resume card.
     *
     * [parentId] is null for the cards the grouping-divergence cases build: a
     * show known only by its TMDB id. [tmdbId] is the id every flavor shares, so
     * it is what [upNextGroupingKeys] pairs on when a card has one.
     */
    private fun localCard(
        parentId: String?,
        title: String,
        tmdbId: Int? = null
    ): UpNextItem = UpNextItem(
        id = "history:${parentId ?: "tmdb:$tmdbId"}:1:1",
        title = title,
        poster = null,
        badge = UpNextBadge.CONTINUE_WATCHING,
        parentId = parentId,
        parentType = "series",
        tmdbId = tmdbId,
        season = 1,
        episode = 1,
        historyRowId = "${parentId ?: "tmdb:$tmdbId"}:1:1",
        recencyTimestamp = 1_000L
    )

    /**
     * A local advance card: the rail's `nextup:` pointer at a show's next
     * unwatched episode. No source is set, exactly as the walk builds them -
     * which is why the feed seeding could not carry them and the slot exists.
     */
    private fun advanceCard(
        parentId: String,
        title: String,
        episode: Int
    ): UpNextItem = UpNextItem(
        id = "nextup:$parentId",
        title = title,
        poster = null,
        badge = UpNextBadge.NEXT_UP,
        subtitle = "Up Next - S1E$episode",
        parentId = parentId,
        parentType = "series",
        season = 1,
        episode = episode,
        recencyTimestamp = 3_000L
    )

    @Test
    fun `a late kids leg arrival after a switch to profile 1 lands nothing and is counted`() =
        runBlocking {
            var activeProfile = "kids"
            var passCurrent = true
            val published = mutableListOf<List<UpNextItem>>()
            val saved = mutableListOf<TrackerFeed>()
            val traces = mutableListOf<String>()
            val arrivals = ContinueWatchingArrivals(
                localCards = listOf(local),
                resumeAuthority = ResumeAuthority.DEFAULT,
                previousTrackerCards = emptyList(),
                locallyFinished = { items -> items },
                dismiss = { items -> items },
                publish = { items, _ -> published += items },
                saveFeed = { feed, _ -> saved += feed },
                trace = { line -> traces += line },
                coalesceMs = 0L,
                passProfileId = "kids",
                currentPassProfileId = { activeProfile },
                isPassCurrent = { passCurrent }
            )
            arrivals.publishLocal()
            val publishedBefore = published.size

            activeProfile = "profile-1"
            arrivals.arrive(TrackerFeed.SIMKL, listOf(simklCard), legProfileId = "kids")

            assertEquals("the stale kids cards are never painted", publishedBefore, published.size)
            assertTrue("the stale kids cards are never seeded", saved.isEmpty())
            assertEquals(1, arrivals.rejectedArrivals())
            val line = arrivals.rejectedArrivalsLine()
            assertTrue(line.contains("count=1"))
            assertTrue(line.contains("SIMKL:1"))
            assertTrue(line.contains("pass=kids"))
            assertTrue(line.contains("active=profile-1"))
            assertTrue(
                traces.any {
                    it.contains("cwFeedRejected") &&
                        it.contains("leg=kids") &&
                        it.contains("pass=kids") &&
                        it.contains("active=profile-1") &&
                        it.contains("rejected=1")
                }
            )
        }

    @Test
    fun `the reverse switch rejects a profile 1 leg arriving while kids is active`() =
        runBlocking {
            var activeProfile = "profile-1"
            val published = mutableListOf<List<UpNextItem>>()
            val saved = mutableListOf<TrackerFeed>()
            val traces = mutableListOf<String>()
            val arrivals = ContinueWatchingArrivals(
                localCards = listOf(local),
                resumeAuthority = ResumeAuthority.DEFAULT,
                previousTrackerCards = emptyList(),
                locallyFinished = { items -> items },
                dismiss = { items -> items },
                publish = { items, _ -> published += items },
                saveFeed = { feed, _ -> saved += feed },
                trace = { line -> traces += line },
                coalesceMs = 0L,
                passProfileId = "profile-1",
                currentPassProfileId = { activeProfile },
                isPassCurrent = { true }
            )
            arrivals.publishLocal()
            val publishedBefore = published.size

            activeProfile = "kids"
            arrivals.arrive(TrackerFeed.TRAKT, listOf(traktCard), legProfileId = "profile-1")

            assertEquals(publishedBefore, published.size)
            assertTrue(saved.isEmpty())
            assertEquals(1, arrivals.rejectedArrivals())
            assertTrue(arrivals.rejectedArrivalsLine().contains("pass=profile-1"))
            assertTrue(arrivals.rejectedArrivalsLine().contains("active=kids"))
            assertTrue(
                traces.any {
                    it.contains("cwFeedRejected") &&
                        it.contains("leg=profile-1") &&
                        it.contains("reason=pass-profile-inactive")
                }
            )
        }

    @Test
    fun `a mismatched leg or stale pass is rejected even while the pass profile is active`() =
        runBlocking {
            var passCurrent = true
            val published = mutableListOf<List<UpNextItem>>()
            val saved = mutableListOf<TrackerFeed>()
            val arrivals = ContinueWatchingArrivals(
                localCards = listOf(local),
                resumeAuthority = ResumeAuthority.DEFAULT,
                previousTrackerCards = emptyList(),
                locallyFinished = { items -> items },
                dismiss = { items -> items },
                publish = { items, _ -> published += items },
                saveFeed = { feed, _ -> saved += feed },
                coalesceMs = 0L,
                passProfileId = "profile-1",
                currentPassProfileId = { "profile-1" },
                isPassCurrent = { passCurrent }
            )
            arrivals.publishLocal()
            val publishedBefore = published.size

            arrivals.arrive(TrackerFeed.MDBLIST, listOf(simklCard), legProfileId = "kids")
            passCurrent = false
            arrivals.arrive(TrackerFeed.MDBLIST, listOf(simklCard), legProfileId = "profile-1")

            assertEquals(publishedBefore, published.size)
            assertTrue(saved.isEmpty())
            assertEquals(2, arrivals.rejectedArrivals())
        }

    private fun trackerCard(
        source: ResumeSource,
        parentId: String,
        title: String,
        episode: Int = 1
    ): UpNextItem = UpNextItem(
        id = "${source.name.lowercase()}:$parentId:$episode",
        title = title,
        poster = null,
        badge = UpNextBadge.NEXT_UP,
        subtitle = "Up Next - S1E$episode",
        parentId = parentId,
        parentType = "series",
        season = 1,
        episode = episode,
        resumeSource = source,
        recencyTimestamp = 2_000L
    )
}
