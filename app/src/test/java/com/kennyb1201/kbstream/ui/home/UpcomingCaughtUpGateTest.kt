package com.kennyb1201.kbstream.ui.home

import com.kennyb1201.kbstream.data.bingecat.BingeCatHistoryEpisodeEntry
import com.kennyb1201.kbstream.data.bingecat.BingeCatHistoryItem
import com.kennyb1201.kbstream.data.bingecat.BingeCatIds
import com.kennyb1201.kbstream.data.bingecat.BingeCatMedia
import com.kennyb1201.kbstream.data.bingecat.BingeCatWatchedSnapshot
import com.kennyb1201.kbstream.data.bingecat.bingeCatWatchedSnapshot
import com.kennyb1201.kbstream.data.history.WatchHistoryEntity
import com.kennyb1201.kbstream.data.trakt.TraktShowWatch
import com.kennyb1201.kbstream.data.trakt.TraktWatchedSnapshot
import com.kennyb1201.kbstream.data.watched.LocalSeriesProgress
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Upcoming rail's caught-up gate and its union (spec F1-F3, T1-T7).
 *
 * The field report: MobLand (finished S2E8) and Tulsa King (S4E4) were both
 * missing from Upcoming although both finishes had reached Simkl and both shows
 * were on the newest build. Two gates were wrong, and this file pins both:
 *
 *  - the gate asked for EVERY aired episode (`LocalSeriesProgress.isCaughtUp`),
 *    which a pruned or partial row set can never prove - the decisive evidence,
 *    the last aired episode watched, was in the rows all along (T1, T4);
 *  - the rail's sources were treated as opinions that could veto each other,
 *    when the only question is whether ANY source proved the show caught up
 *    (T3-T7).
 *
 * The rule tests are behavioural; the wiring (which source feeds which leg, and
 * that no leg gates another) is pinned from the sources, because this module has
 * no ViewModel harness - S1-S6 are the field's own checks.
 */
class UpcomingCaughtUpGateTest {

    private fun source(relative: String): String {
        val root = findSourceRoot()
        val file = File(root, relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun findSourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("source root not found")
    }

    private fun slides(rowId: String, parentId: String, season: Int, episode: Int) =
        WatchHistoryEntity(
            id = rowId,
            parentId = parentId,
            type = "series",
            name = parentId,
            poster = null,
            streamUrl = null,
            season = season,
            episode = episode,
            positionMs = 0L,
            durationMs = 1_000_000L,
            updatedAt = 1L,
            isCompleted = true,
            completedAt = 1L
        )

    private fun candidate(
        parentId: String,
        watched: Set<Pair<Int, Int>>,
        source: String,
        title: String? = null
    ) = CaughtUpShowCandidate(
        parentId = parentId,
        watchedEpisodes = watched,
        title = title,
        source = source,
        fromTracker = source != "local"
    )

    // ── T1: last-aired-watched is the rail's test ──────────────────────────

    @Test
    fun `the last aired episode watched is caught up, a sparse set is not`() {
        assertTrue(
            "T1/T4: MobLand's own evidence - S2E8 watched, last aired S2E8",
            LocalSeriesProgress.isCaughtUpOnLastAired(
                completedEpisodes = setOf(2 to 8),
                lastAiredSeason = 2,
                lastAiredEpisode = 8
            )
        )
        assertFalse(
            "T1/T7: the frontier episode itself unwatched is NOT caught up",
            LocalSeriesProgress.isCaughtUpOnLastAired(
                completedEpisodes = setOf(2 to 7),
                lastAiredSeason = 2,
                lastAiredEpisode = 8
            )
        )
        assertFalse(
            "T1: no evidence, no card",
            LocalSeriesProgress.isCaughtUpOnLastAired(
                completedEpisodes = emptySet(),
                lastAiredSeason = 2,
                lastAiredEpisode = 8
            )
        )
        assertFalse(
            "T1: an unknown frontier proves nothing either",
            LocalSeriesProgress.isCaughtUpOnLastAired(
                completedEpisodes = setOf(2 to 8),
                lastAiredSeason = null,
                lastAiredEpisode = 8
            )
        )
        assertFalse(
            "T1: neither does an episode number that cannot be an episode",
            LocalSeriesProgress.isCaughtUpOnLastAired(
                completedEpisodes = setOf(2 to 8),
                lastAiredSeason = 2,
                lastAiredEpisode = 0
            )
        )
    }

    @Test
    fun `the full-run rule keeps failing a sparse set for its own callers`() {
        assertFalse(
            "F1b: the badge's rule is unchanged - (2,8) alone is not a complete run",
            LocalSeriesProgress.isCaughtUp(
                completedEpisodes = setOf(2 to 8),
                seasonEpisodeCounts = mapOf(1 to 8, 2 to 9),
                lastAiredSeason = 2,
                lastAiredEpisode = 8
            )
        )
        assertTrue(
            "and it still answers its own question for a complete run",
            LocalSeriesProgress.isCaughtUp(
                completedEpisodes = (1..8).map { 1 to it }.toSet() + (1..9).map { 2 to it }.toSet(),
                seasonEpisodeCounts = mapOf(1 to 8, 2 to 9),
                lastAiredSeason = 2,
                lastAiredEpisode = 8
            )
        )
    }

    // ── T4: the card builder reads the new rule, and the blob cannot veto ──

    @Test
    fun `the card builder gates on the last aired episode, not the full run`() {
        val viewModel = source("com/kennyb1201/kbstream/ui/home/HomeViewModel.kt")
        val card = viewModel.slice("private suspend fun buildCaughtUpUpcomingCard(", "val title =")

        assertTrue(
            "F1b: the builder asks the rail's own rule - for every candidate except the " +
                "flagged in-progress anime (spec 2026-11-29), whose next unaired episode " +
                "is Upcoming's even with a backlog",
            card.contains("LocalSeriesProgress.isCaughtUpOnLastAired(")
        )
        assertTrue(
            "and the one bypass is the candidate's own anime flag, nothing wider",
            card.contains("candidate.inProgress ||")
        )
        assertFalse(
            "F1b: and no longer the badge's, which is what dropped both shows",
            card.contains("LocalSeriesProgress.isCaughtUp(")
        )
        assertFalse(
            "F1b: the per-season episode counts are no longer its input",
            card.contains("seasonEpisodeCounts")
        )
        // The three legs are separate statements now - the build's timing line
        // (spec 2026-11-29, F0) times each one around its own call - so the
        // union is pinned where it is actually made: the builder's argument.
        val union = viewModel.slice("val repairStartedAtMs = SystemClock.elapsedRealtime()", "stats.buildMs =")
        assertTrue(
            "F3b: the Simkl leg is one contributor in the union, never a gate over it",
            union.contains("repairCaughtUpAirDates(caughtUp)") &&
                union.contains("loadCaughtUpUpcomingItems()") &&
                union.contains("loadLocalCaughtUpUpcomingItems()") &&
                union.contains("buildUpcomingSchedule(repaired + simkl + local)")
        )
        assertFalse(
            "F3a: the local leg does not consult Simkl at all - which is why a stale " +
                "blob cannot hide a show it proves",
            viewModel
                .slice(
                    "private suspend fun loadLocalCaughtUpCandidates(",
                    "F2b/F3a: the union"
                )
                .contains("simklRepository")
        )
    }

    // ── T2: BingeCat is a leg of the same shape as Trakt's ─────────────────

    @Test
    fun `BingeCat's snapshot builds the same candidate Trakt's does`() {
        val snapshot = bingeCatWatchedSnapshot(
            listOf(
                BingeCatHistoryItem(
                    id = "row",
                    kind = "episodes",
                    type = "show",
                    show = BingeCatMedia(
                        title = "Tulsa King",
                        ids = BingeCatIds(imdb = "tt16308622")
                    ),
                    episodes = listOf(
                        BingeCatHistoryEpisodeEntry(season = 4, number = 4)
                    )
                )
            )
        )

        val fromBingeCat = bingeCatCaughtUpCandidates(snapshot, max = 25).single()
        val fromTrakt = traktCaughtUpCandidates(
            snapshot = TraktWatchedSnapshot(
                shows = listOf(
                    TraktShowWatch(
                        idKeys = setOf("tt16308622"),
                        episodes = setOf(4 to 4)
                    )
                )
            ),
            max = 25
        ).single()

        assertEquals("the same parent id form", fromTrakt.parentId, fromBingeCat.parentId)
        assertEquals("the same evidence", fromTrakt.watchedEpisodes, fromBingeCat.watchedEpisodes)
        assertEquals("the same tracker treatment", fromTrakt.fromTracker, fromBingeCat.fromTracker)
        assertEquals("F2c: and the trace can name which tracker it was", "bingecat", fromBingeCat.source)
        assertTrue(
            "and the local set the rule reads is the tracker's own evidence",
            LocalSeriesProgress.isCaughtUpOnLastAired(
                completedEpisodes = fromBingeCat.watchedEpisodes,
                lastAiredSeason = 4,
                lastAiredEpisode = 4
            )
        )
    }

    @Test
    fun `BingeCat unwired, unscoped or unreadable is a soft empty leg`() {
        assertTrue(
            "T2: no snapshot is no candidates - the rail is whatever else proved",
            bingeCatCaughtUpCandidates(BingeCatWatchedSnapshot(emptyList()), max = 25).isEmpty()
        )

        val viewModel = source("com/kennyb1201/kbstream/ui/home/HomeViewModel.kt")
        val leg = viewModel.slice("val bingecat =", "trackers = mdbList + trakt + bingecat")
        // The repository is injected now (spec 2026-11-22, item 3): the leg
        // reads the field, and stays inside the same caught read.
        assertTrue(
            "F2a: a thrown read is caught, not propagated",
            leg.contains("runCatchingCancellable {") &&
                leg.contains("bingecatRepository") &&
                leg.contains(".watchedHistorySnapshot()") &&
                leg.contains(".orEmpty()")
        )

        val repository = source(
            "com/kennyb1201/kbstream/data/bingecat/BingeCatRepository.kt"
        )
        val read = repository.slice("suspend fun watchedHistorySnapshot(", "private suspend fun")
        assertTrue(
            "F2a: isReady and the history:read scope gate the request itself",
            read.contains("if (!isReady()) return null") &&
                read.contains("if (!BingeCatWriteRules.hasHistoryReadScope(store.scope())) return null")
        )
        assertTrue(
            "F2a: and the scope it asks for is the contract's own history:read",
            source("com/kennyb1201/kbstream/data/bingecat/BingeCatConfig.kt")
                .contains("const val HISTORY_READ_SCOPE = \"history:read\"")
        )
        assertTrue(
            "F2a: the feed's episodes[] is what the fold reads - season + number",
            source("com/kennyb1201/kbstream/data/bingecat/BingeCatModels.kt")
                .contains("@Json(name = \"episodes\") val episodes: List<BingeCatHistoryEpisodeEntry>")
        )
    }

    // ── the MDBList leg counts shows, and the rail still draws one card ─────

    private fun upNextCard(parentId: String, tmdbId: Int? = null): UpNextItem =
        UpNextItem(
            id = "history:$parentId:1:1",
            title = "The Show",
            poster = null,
            badge = UpNextBadge.CONTINUE_WATCHING,
            parentId = parentId,
            parentType = "series",
            season = 1,
            episode = 1,
            startPositionMs = 0L,
            progressPercent = null,
            recencyTimestamp = 1_000L,
            tmdbId = tmdbId
        )

    private fun upcomingRow(parentId: String, tmdbId: Int? = null): UpcomingEpisode =
        UpcomingEpisode(
            id = "upcoming:$parentId",
            parentId = parentId,
            parentType = "series",
            title = "The Show",
            poster = null,
            backdrop = null,
            season = 2,
            episode = 1,
            airDateEpochMs = 9_000L,
            airDateLabel = "Today"
        )

    @Test
    fun `a dual-form show is one candidate and one card`() {
        val mdbList = mdbListCaughtUpCandidates(
            startedShowKeys = setOf("tt1234567", "tmdb:456"),
            episodeKeys = setOf("tt1234567:1:1", "tmdb:456:1:1"),
            max = 25,
            aliases = mapOf("tmdb:456" to "tt1234567")
        )
        val local = candidate("tt1234567", setOf(1 to 1), "local", title = "The Show")

        val merged = mergeCaughtUpCandidates(local = listOf(local), trackers = mdbList)

        assertEquals("the leg hands the merge one candidate per show", 1, mdbList.size)
        assertEquals("so the merge has no second form to drop", 1, merged.size)
        assertEquals("and the local card still wins", "local", merged.single().source)

        // The backstop is untouched: even if a second form did reach the
        // schedule, the resolved TMDB id collapses it.
        val rows = selectUpcomingPerShow(
            listOf(
                upNextCard("tt1234567", tmdbId = 456) to upcomingRow("tt1234567"),
                upNextCard("tmdb:456", tmdbId = 456) to upcomingRow("tmdb:456")
            )
        )

        assertEquals("no duplicate cards for one show", 1, rows.size)
    }

    // ── MAL joins the in-progress half (2026-11-30) ──────────────────────

    @Test
    fun `a show completed on AniList and in progress on MAL merges to one candidate`() {
        // The merge is unchanged; 2026-11-30 is just the first time a MAL
        // candidate can arrive on the in-progress side and meet it.
        val completed = candidate("tt42", setOf(1 to 12), "anilist", title = "The Show")
        val inProgress = candidate("tt42", setOf(1 to 5), "mal", title = "The Show")
            .copy(inProgress = true)

        val merged =
            mergeCaughtUpCandidates(local = emptyList(), trackers = listOf(completed, inProgress))

        assertEquals("one card for one show, not two", 1, merged.size)
        assertEquals("the first leg still wins the card", "anilist", merged.single().source)
        assertEquals(
            "and both legs' pairs are evidence on it",
            setOf("anilist", "mal"),
            merged.single().evidenceSources
        )
        assertEquals(setOf(1 to 12, 1 to 5), merged.single().watchedEpisodes)
        assertTrue(
            "with the winner's flag: a show completed elsewhere is not gated as in-progress",
            !merged.single().inProgress
        )
    }

    // ── T3/T5/T6: the union is the rail ────────────────────────────────────

    @Test
    fun `with no Simkl the rail is still built from this profile's own rows`() {
        val local = localCaughtUpCandidates(
            rows = listOf(slides("e", "tt16308622", season = 4, episode = 4)),
            max = 25
        )
        val merged = mergeCaughtUpCandidates(local = local, trackers = emptyList())

        assertEquals("T3: one local candidate, no tracker needed", 1, merged.size)
        assertEquals("local", merged.single().source)
        assertTrue(
            "T3: and it passes the rail's gate on its own evidence",
            LocalSeriesProgress.isCaughtUpOnLastAired(
                completedEpisodes = merged.single().watchedEpisodes,
                lastAiredSeason = 4,
                lastAiredEpisode = 4
            )
        )
    }

    @Test
    fun `a finish only a tracker holds still becomes a candidate`() {
        val merged = mergeCaughtUpCandidates(
            local = emptyList(),
            trackers = listOf(candidate("tt13111078", setOf(2 to 8), "trakt"))
        )

        assertEquals("T5: no local row on this device is not a reason to hide it", 1, merged.size)
        assertEquals("tt13111078", merged.single().parentId)
        assertEquals("trakt", merged.single().source)
    }

    @Test
    fun `one show known by two sources is one candidate, and the local one wins`() {
        val local = candidate("tt13111078", setOf(2 to 8), "local", title = "MobLand")
        val merged = mergeCaughtUpCandidates(
            local = listOf(local),
            trackers = listOf(
                candidate("tt13111078", setOf(2 to 7), "trakt"),
                candidate("tt13111078", setOf(2 to 8), "bingecat"),
                candidate("tt99999999", setOf(1 to 1), "mdblist")
            )
        )

        assertEquals(
            "T6: three sources naming one show with the same id are ONE candidate",
            2,
            merged.size
        )
        assertEquals(
            "T6: the local candidate is the one kept, with this profile's title",
            "MobLand",
            merged.first().title
        )
        assertEquals("local", merged.first().source)
        assertEquals(
            "and the loser's pairs are not lost with it (spec 2026-11-29, G2): " +
                "the union holds both sources' evidence",
            setOf(2 to 7, 2 to 8),
            merged.first().watchedEpisodes
        )
        assertEquals(
            "and an unrelated show from another tracker keeps its own card",
            "tt99999999",
            merged[1].parentId
        )
    }

    // ── spec 2026-11-29 (G2): the merge unions episode evidence ────────────
    //
    // The field case: a show finished on another device vanishes from Upcoming
    // unless Simkl also knows it. Local history holds it through S2E7, Trakt
    // holds the finale S2E8; first-wins dropped the Trakt candidate and its pair
    // with it, so the card's caught-up re-check refused evidence the rail had
    // already collected.

    @Test
    fun `a winner behind the frontier takes the loser's finale`() {
        val merged =
            mergeCaughtUpCandidates(
                local =
                    listOf(
                        candidate("tt13111078", setOf(2 to 7), "local", title = "MobLand")
                    ),
                trackers = listOf(candidate("tt13111078", setOf(2 to 8), "trakt"))
            )

        assertEquals("one candidate per show", 1, merged.size)
        assertEquals(
            "the union holds both sources' pairs",
            setOf(2 to 7, 2 to 8),
            merged.single().watchedEpisodes
        )
        assertEquals(
            "the local candidate still wins its display fields",
            "MobLand",
            merged.single().title
        )
        assertEquals("local", merged.single().source)
        assertTrue(
            "and the re-check now passes on evidence the rail already had",
            LocalSeriesProgress.isCaughtUpOnLastAired(
                completedEpisodes = merged.single().watchedEpisodes,
                lastAiredSeason = 2,
                lastAiredEpisode = 8
            )
        )
        assertEquals(
            "the diagnostics can name both contributors, winner first",
            listOf("local", "trakt"),
            merged.single().evidenceSources.toList()
        )
    }

    @Test
    fun `a tracker winner takes another tracker's pair`() {
        val merged =
            mergeCaughtUpCandidates(
                local = emptyList(),
                trackers =
                    listOf(
                        candidate("tt1", setOf(2 to 7), "trakt"),
                        candidate("tt1", setOf(2 to 8), "bingecat")
                    )
            )

        assertEquals(1, merged.size)
        assertEquals(setOf(2 to 7, 2 to 8), merged.single().watchedEpisodes)
        assertEquals("the first tracker still wins", "trakt", merged.single().source)
        assertTrue("and it is still a tracker card", merged.single().fromTracker)
        assertEquals(
            listOf("trakt", "bingecat"),
            merged.single().evidenceSources.toList()
        )
    }

    @Test
    fun `the union adds evidence, it never invents it`() {
        val merged =
            mergeCaughtUpCandidates(
                local = listOf(candidate("tt1", setOf(2 to 7), "local")),
                trackers = listOf(candidate("tt1", setOf(2 to 7), "trakt"))
            )

        assertEquals("still one candidate", 1, merged.size)
        assertEquals(
            "and the same pair, not a pair nobody recorded",
            setOf(2 to 7),
            merged.single().watchedEpisodes
        )
        assertFalse(
            "so a frontier no source holds still refuses",
            LocalSeriesProgress.isCaughtUpOnLastAired(
                completedEpisodes = merged.single().watchedEpisodes,
                lastAiredSeason = 2,
                lastAiredEpisode = 8
            )
        )
    }

    @Test
    fun `a locally-known show keeps its MDBList pairs without spending a slot`() {
        val startedShowKeys = setOf("tt1", "tt2")
        val episodeKeys = setOf("tt1:2:7", "tt1:2:8", "tt2:1:1")
        val known = setOf("tt1")

        val admitted =
            mdbListCaughtUpCandidates(
                startedShowKeys = startedShowKeys,
                episodeKeys = episodeKeys,
                max = 25,
                known = known
            )
        assertEquals(
            "the covered show still spends no cap slot",
            listOf("tt2"),
            admitted.map { it.parentId }
        )

        val evidence =
            mdbListKnownShowEvidence(
                startedShowKeys = startedShowKeys,
                episodeKeys = episodeKeys,
                known = known
            )
        assertEquals(
            "and its evidence comes back anyway",
            listOf("tt1"),
            evidence.map { it.parentId }
        )
        assertEquals(setOf(2 to 7, 2 to 8), evidence.single().watchedEpisodes)

        val merged =
            mergeCaughtUpCandidates(
                local =
                    listOf(
                        candidate("tt1", setOf(2 to 7), "local", title = "MobLand")
                    ),
                trackers = admitted + evidence
            )
        assertEquals(
            "and the local winner absorbs the tracker's finale",
            setOf(2 to 7, 2 to 8),
            merged.first().watchedEpisodes
        )
        assertEquals("still one card, with the local title", "MobLand", merged.first().title)

        val aliased =
            mdbListKnownShowEvidence(
                startedShowKeys = setOf("tmdb:456"),
                episodeKeys = setOf("tmdb:456:2:8"),
                aliases = mapOf("tmdb:456" to "tt1"),
                known = setOf("tt1")
            )
        assertEquals(
            "an alias pair still meets the local tt form",
            1,
            aliased.size
        )
    }

    @Test
    fun `the merge still returns one entry per show in the sources' order`() {
        val merged =
            mergeCaughtUpCandidates(
                local =
                    listOf(
                        candidate("tt1", setOf(1 to 1), "local"),
                        candidate("tt2", setOf(1 to 1), "local")
                    ),
                trackers =
                    listOf(
                        candidate("tt2", setOf(1 to 2), "trakt"),
                        candidate("tt3", setOf(1 to 1), "trakt")
                    )
            )

        assertEquals(
            "local order, then the tracker's first-seen order",
            listOf("tt1", "tt2", "tt3"),
            merged.map { it.parentId }
        )
        assertEquals(
            "and the collision still unions",
            setOf(1 to 1, 1 to 2),
            merged[1].watchedEpisodes
        )
    }

    @Test
    fun `with no tracker candidates the local list is returned untouched`() {
        val local = listOf(candidate("tt1", setOf(2 to 7), "local"))

        assertEquals(
            "the zero-tracker path is the early return, byte for byte",
            local,
            mergeCaughtUpCandidates(local = local, trackers = emptyList())
        )
    }

    // ── T7: the refusals still refuse ──────────────────────────────────────

    @Test
    fun `a show whose last aired episode is unwatched earns no card from any source`() {
        val behind = setOf(1 to 1, 2 to 7)

        listOf(
            candidate("tt13111078", behind, "local"),
            candidate("tt13111078", behind, "mdblist"),
            candidate("tt13111078", behind, "trakt"),
            candidate("tt13111078", behind, "bingecat")
        ).forEach { show ->
            assertFalse(
                "T7: ${show.source} proves (2,7), the frontier is (2,8) - no card",
                LocalSeriesProgress.isCaughtUpOnLastAired(
                    completedEpisodes = show.watchedEpisodes,
                    lastAiredSeason = 2,
                    lastAiredEpisode = 8
                )
            )
        }
    }

    @Test
    fun `the rail's dismissals and kids gate still run over the merged set`() {
        val viewModel = source("com/kennyb1201/kbstream/ui/home/HomeViewModel.kt")
        val localLeg = viewModel.slice(
            "private suspend fun loadLocalCaughtUpUpcomingItems()",
            "private fun localCaughtUpUpcomingCache("
        )
        val candidates = viewModel.slice(
            "private suspend fun loadLocalCaughtUpCandidates(",
            "private suspend fun buildCaughtUpUpcomingCard("
        )

        assertTrue(
            "T7: a dropped show stays dropped - the shared gate runs after the build",
            localLeg.contains("applyContinueWatchingDismissals(")
        )
        assertTrue(
            "F2b: and the leg is one per-show list after the merge",
            candidates.contains("mergeCaughtUpCandidates(")
        )
    }

    // ── source helpers ────────────────────────────────────────────────────

    private fun String.slice(startMarker: String, endMarker: String): String {
        val start = indexOf(startMarker)
        assertTrue("$startMarker is missing", start >= 0)
        val end = indexOf(endMarker, start)
        assertTrue("$endMarker must follow $startMarker", end > start)
        return substring(start, end)
    }
}
