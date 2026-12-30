package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Continue Watching's two new next-episode legs (Slice A: X1-X5).
 *
 * The rule that decides whether a tracker row becomes a card is pure and is
 * exercised here; the loaders themselves need a database, a tracker session and
 * a network, so the wiring that has to hold - every configured feed is read, the
 * Trakt slot arrives once, a failed read publishes nothing, BingeCat's history is
 * read once per build and folded into the watched union - is pinned from source.
 */
class ContinueWatchingTrackerLegsTest {

    // ── the admission rule (X1b / X3b) ─────────────────────────────────────

    @Test
    fun `a show with something left to watch is a candidate`() {
        assertFalse(
            "the walk answered a pair and the totals say there is more",
            ResolvedHomeSeriesTarget(
                season = 2,
                episode = 3,
                episodesWatched = 9,
                episodesTotal = 16
            ).isCaughtUpByTotals()
        )
    }

    @Test
    fun `a show the walk counted as fully watched is not a candidate`() {
        assertTrue(
            "every aired episode watched: the next appearance is Upcoming's, not CW's",
            ResolvedHomeSeriesTarget(
                season = 1,
                episode = 12,
                episodesWatched = 12,
                episodesTotal = 12
            ).isCaughtUpByTotals()
        )
    }

    @Test
    fun `an uncounted show keeps its card`() {
        // The resolver answers the pair it knows, with null totals, when the
        // watched state could not be read completely. An unreadable state cannot
        // prove a backlog is finished, and dropping here would hide a show the
        // viewer is in the middle of.
        assertFalse(
            "no totals is unknown, not zero",
            ResolvedHomeSeriesTarget(
                season = 3,
                episode = 4,
                episodesWatched = null,
                episodesTotal = null
            ).isCaughtUpByTotals()
        )
        assertFalse(
            "and a zero total is a season list TMDB did not answer",
            ResolvedHomeSeriesTarget(
                season = 1,
                episode = 1,
                episodesWatched = 0,
                episodesTotal = 0
            ).isCaughtUpByTotals()
        )
    }

    @Test
    fun `the new legs' cards are tracker cards, so the tracker rules apply to them`() {
        // The locally-finished filter and the just-completed suppression both key
        // off this predicate: a BingeCat card outside it would escape every rule
        // the other three trackers' cards obey. The anime legs were the next pair
        // to escape it (spec 2026-11-29, audit G13).
        listOf("bingecat", "trakt", "simkl", "mdblist", "anilist", "kitsu", "mal")
            .forEach { prefix ->
                assertTrue(
                    "a $prefix card is tracker-sourced",
                    isTrackerSourcedCard(card("$prefix:next:tt123"))
                )
            }
        assertFalse(
            "a local card is not",
            isTrackerSourcedCard(card("history:tt123:1:1"))
        )
        assertFalse(
            "and neither is a local next-up card",
            isTrackerSourcedCard(card("nextup:tt123"))
        )
    }

    @Test
    fun `the anime legs' real id shape is tracker-sourced too`() {
        // `anilist:next:<parentId>` - the prefix test is on the SERVICE, not on
        // the whole id, because the suffix is the card builder's.
        assertTrue(isTrackerSourcedCard(card("anilist:next:tmdb:97546")))
        assertTrue(isTrackerSourcedCard(card("kitsu:next:tmdb:97546")))
        assertTrue(
            "MAL's is `mal:next:` (spec 2026-11-29 G4, classified by G13's follow-up)",
            isTrackerSourcedCard(card("mal:next:tmdb:97546"))
        )
        assertTrue(
            "the match is case-insensitive, like the other four",
            isTrackerSourcedCard(card("AniList:next:tmdb:97546"))
        )
    }

    @Test
    fun `a BingeCat card's parent id survives the rail's id helper`() {
        // The card's own id carries the source and the suffix; the SHOW is named
        // by parentId, which must stay an id the other sources recognise.
        val card = card("bingecat:next:tt100", parentId = "tt100")
        assertEquals("tt100", upNextIdentifier(card.parentId))
        assertEquals(
            "and the card id is distinct from a paused Trakt session's",
            "tt100",
            upNextIdentifier(card.id.removePrefix("bingecat:next:"))
        )
    }

    // ── the wiring (X1a/X1c/X2/X3/X5) ──────────────────────────────────────

    private val sourceRoot: File by lazy { findSourceRoot() }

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
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private fun source(path: String): String {
        val file = File(sourceRoot, path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun slice(text: String, start: String, end: String): String {
        val from = text.indexOf(start)
        assertTrue("start marker missing: $start", from >= 0)
        val to = text.indexOf(end, from + start.length)
        return text.substring(from, if (to > from) to else text.length)
    }

    private fun viewModel() = source(VIEW_MODEL)

    private fun traktLaunch() =
        slice(viewModel(), "// Trakt arrives ONCE", "// BingeCat's watched history")

    /**
     * Just BingeCat's launch, up to the anime legs the 2026-11-13 spec added
     * beside it. The old end bound was "// MDBList arrives ONCE", which the anime
     * legs were inserted BEFORE - so this slice grew three launches and four
     * arrives that are not BingeCat's, and the single-writer count below read
     * them as BingeCat writing its slot repeatedly.
     */
    private fun bingeCatLaunch() =
        slice(
            viewModel(),
            "// BingeCat's watched history",
            "// The anime legs (spec 2026-11-13, F2)"
        )

    /**
     * Just the MAL launch (spec 2026-11-29, G4): the third anime leg, inserted
     * after Kitsu and before MDBList's launch.
     */
    private fun malLaunch() =
        slice(
            viewModel(),
            "// MAL is the third anime leg",
            "// MDBList arrives ONCE"
        )

    private fun bingeCatLoader() =
        slice(viewModel(), "private suspend fun loadBingeCatUpNextItems(", "\n    /**")

    private fun traktLoader() = slice(
        viewModel(),
        "private suspend fun loadTraktNextEpisodeUpNextItems(",
        "\n    /**"
    )

    /** Trakt's PAUSED leg - the half that used to swallow its own failure. */
    private fun traktPausedLoader() = slice(
        viewModel(),
        "private suspend fun loadTraktUpNextItems(",
        "\n    /**"
    )

    private fun sharedBuilder() = slice(
        viewModel(),
        "private suspend fun buildTrackerNextEpisodeUpNextItem(",
        "\n    private suspend fun buildSimklUpNextItem("
    )

    /** The Simkl builder, sliced to the next member. */
    private fun simklBuilder() = slice(
        viewModel(),
        "private suspend fun buildSimklUpNextItem(",
        "\n    private suspend fun localHistoryParentIds("
    )

    private fun simklLoader() =
        slice(viewModel(), "private suspend fun loadSimklUpNextItems(", "\n    /**")

    private fun caughtUpUpcomingLoader() =
        slice(viewModel(), "private suspend fun loadCaughtUpUpcomingItems(", "\n    /**")

    @Test
    fun `the Trakt feed is read whenever Trakt is configured`() {
        val launch = traktLaunch()
        assertFalse(
            "the resume authority must not decide whether a feed is read",
            launch.contains("ResumeAuthority.TRAKT")
        )
        assertFalse(
            "and the old gate is gone from the merge",
            viewModel().contains("if (resumeAuthority == ResumeAuthority.TRAKT)")
        )
        assertTrue(
            "the leg's own NotConfigured is what stops the read",
            traktLoader().contains("!traktRepository.isConfigured() || !traktRepository.hasToken()")
        )
        assertTrue(
            "and the authority is still read once per merge, for the winner rule",
            // F5 (2026-11-26) moved this read above the local rows build, so
            // the pin is the pair and its hand-off, not their indentation.
            viewModel().contains("val resumeAuthority =") &&
                viewModel().contains(
                    "AppPreferences.getResumeAuthority(getApplication())"
                ) &&
                viewModel().contains("resumeAuthority = resumeAuthority,")
        )
    }

    @Test
    fun `the Trakt slot arrives once, with both halves`() {
        val launch = traktLaunch()
        assertEquals(
            "one launch for the slot: two launches into one slot would replace " +
                "each other",
            1,
            launch.split("launch {").size - 1
        )
        assertEquals(
            "and one arrive per answer branch (Success, NotConfigured), so the " +
                "whole slot is written by one writer",
            2,
            launch.split("arrivals.arrive(").size - 1
        )
        assertTrue(
            "the paused sessions and the next-episode cards are one answer",
            launch.contains("paused + next.items")
        )
        assertTrue(
            "the paused half is read into the slot's own tri-state (spec " +
                "2026-11-29, G6)",
            launch.contains("loadTraktUpNextItems(passProfileId)") &&
                launch.contains("is TraktPausedUpNextResult.Success ->")
        )
        assertTrue(
            "a failed paused read preserves the WHOLE slot: it logs and returns " +
                "before any arrival, so the next-episode answer is dropped too",
            launch.contains("is TraktPausedUpNextResult.Failed ->") &&
                launch.contains("TRAKT paused next-up failed") &&
                launch.contains("preserving existing Up Next data") &&
                launch.contains("if (paused == null) return@launch")
        )
        val failedPaused =
            launch
                .substringAfter("is TraktPausedUpNextResult.Failed ->")
                .substringBefore("TraktPausedUpNextResult.NotConfigured ->")
        assertFalse(
            "and no arrive on that arm: no answer is not an empty answer",
            failedPaused.contains("arrivals.arrive(")
        )
        assertTrue(
            "no account still clears the slot through the next-episode arms",
            launch.contains("TraktPausedUpNextResult.NotConfigured ->") &&
                launch.contains("paused + next.items")
        )
    }

    @Test
    fun `a paused read that throws is Failed, not an empty answer`() {
        val loader = traktPausedLoader()

        assertTrue(
            "the FETCH decides the arm, and no longer degrades to an empty list",
            loader.contains("return@withProfile TraktPausedUpNextResult.Failed(e)") &&
                !loader.contains("getOrDefault(emptyList())")
        )
        assertTrue(
            "a configured account with nothing paused is still an ANSWER, so " +
                "cleared sessions still go",
            loader.contains(
                "if (sessions.isEmpty()) return@withProfile TraktPausedUpNextResult.Success(emptyList())"
            )
        )
        assertTrue(
            "one unresolvable session still drops only its own row",
            loader.contains("runCatchingCancellable { buildTraktUpNextItem(session) }")
        )
        assertTrue(
            "and the leg's answer has a tri-state of its own",
            source(HOME_UP_NEXT).contains("internal sealed interface TraktPausedUpNextResult")
        )
    }

    @Test
    fun `a failed read publishes nothing, an unconfigured one clears the slot`() {
        val launch = traktLaunch()
        val failed = slice(launch, "is TraktNextUpResult.Failed ->", "\n                                }")
        assertTrue(
            "no answer is not an empty answer",
            failed.contains("preserving existing Up Next data")
        )
        assertFalse(
            "so the whole slot keeps its previous cards",
            failed.contains("arrivals.arrive")
        )
        assertTrue(
            "an account that is gone is a different state: the stale cards go",
            launch.contains("TraktNextUpResult.NotConfigured ->")
        )
    }

    @Test
    fun `the Trakt leg reads the watched snapshot and enumerates started shows`() {
        val loader = traktLoader()
        assertTrue(
            "the cached watched snapshot, not a new read of the account",
            loader.contains("traktRepository.watchedSnapshot()")
        )
        assertTrue(
            "a row with no watched episode proves nothing",
            loader.contains("filter { row -> row.episodes.isNotEmpty()")
        )
        assertTrue(
            "A2: Trakt-completed rows are filtered before next-up admission",
            loader.contains("!row.completed")
        )
        val identity = slice(
            viewModel(),
            "private fun traktNextEpisodeParentId(",
            "\n    /**"
        )
        assertTrue(
            "identity is IMDb first, then tmdb:, then any canonical form",
            identity.contains("startsWith(\"tt\")") &&
                identity.contains("startsWith(\"tmdb:\")") &&
                identity.contains("?: row.idKeys.firstOrNull()")
        )
        assertTrue(
            "and a row with no usable id is skipped, never guessed at",
            identity.contains("String?")
        )
        assertTrue(
            "the paused leg's concurrency, and no count cap (spec 2026-11-29): " +
                "the batch helper bounds parallelism, never how many shows the " +
                "leg may contribute",
            loader.contains("concurrency = traktUpNextConcurrency(rows.size)") &&
                !loader.contains(".take(")
        )
        assertTrue(
            "one unresolvable show drops that row only",
            loader.contains("buildInRecencyBatches(") &&
                viewModel().contains(
                    "val result = runCatchingCancellable { build(item) }.getOrNull()"
                )
        )
        assertTrue(
            "and the leg logs the Simkl line's shape",
            loader.contains("\"TRAKT next-up load succeeded: \"") &&
                loader.contains("raw=\${snapshot.shows.size}")
        )
    }

    @Test
    fun `the BingeCat leg checks its own gates before it reads`() {
        val loader = bingeCatLoader()
        val gatesAt = loader.indexOf("if (!repository.isReady())")
        val scopeAt = loader.indexOf("hasHistoryReadScope(repository.accountScope())")
        val readAt = loader.indexOf("watchedHistorySnapshot()")

        assertTrue("isReady is checked", gatesAt >= 0)
        assertTrue("the history:read scope is checked", scopeAt >= 0)
        assertTrue(
            "both gates are asked BEFORE the request - the repository answers " +
                "null for a gate and for a failed page alike, so past the gates " +
                "a null can only be a failure",
            gatesAt < readAt && scopeAt < readAt
        )
        assertTrue(
            "a gate is NotConfigured, so no request earns a 403 it would swallow",
            loader.contains("return@withProfile BingeCatNextUpResult.NotConfigured")
        )
        assertTrue(
            "a null after the gates is a failed read",
            loader.contains("BingeCatNextUpResult.Failed(")
        )
        assertEquals(
            "ONE paged read per build: the feed has no cache of its own",
            1,
            loader.split("watchedHistorySnapshot()").size - 1
        )
        assertTrue(
            "the same concurrency helper as the other legs",
            loader.contains("buildInRecencyBatches(") &&
                loader.contains("concurrency = BINGECAT_UP_NEXT_CONCURRENCY")
        )
        // Batch G1 (2026-12-23): the BingeCat leg cap is removed so a show
        // ranked past 40 reaches Continue Watching; the build stays incremental.
        assertFalse(
            "the BingeCat leg must not cap at 40 shows",
            loader.contains(".take(MAX_BINGECAT_UP_NEXT_SHOWS)") ||
                loader.contains("MAX_BINGECAT_UP_NEXT_SHOWS")
        )
        assertTrue(
            "and the same log shape",
            loader.contains("\"BINGECAT next-up load succeeded: \"")
        )
    }

    @Test
    fun `the BingeCat feed arrives in its own slot, last in the merge`() {
        val vm = viewModel()
        assertTrue(
            "the slot exists",
            vm.contains("arrivals.arrive(\n                                            TrackerFeed.BINGECAT")
        )
        assertTrue(
            "an unconfigured mapping clears it",
            bingeCatLaunch().contains("BingeCatNextUpResult.NotConfigured ->")
        )
        assertTrue(
            "a failed read preserves it",
            bingeCatLaunch().contains("preserving existing Up Next data")
        )
        assertEquals(
            "one launch and one arrive per answer branch: a single writer for " +
                "the slot",
            1,
            bingeCatLaunch().split("launch {").size - 1
        )
        assertEquals(
            2,
            bingeCatLaunch().split("arrivals.arrive(").size - 1
        )
    }

    @Test
    fun `both legs build one card shape`() {
        val builder = sharedBuilder()
        assertTrue(
            "the legs share a builder rather than inventing a second card shape",
            viewModel().contains("idPrefix = \"trakt:next:\",") &&
                viewModel().contains("idPrefix = \"bingecat:next:\",")
        )
        assertTrue(
            "the card's id is distinct from a paused session's",
            builder.contains("id = \"\$idPrefix\$parentId\"")
        )
        assertTrue(
            "the walk's pair, not the tracker's, is what the card points at",
            builder.contains("season = resolvedTarget.season")
        )
        assertTrue(
            "tracker recency comes from the snapshot's own watch time, not row order",
            builder.contains("trackerRecencyMs") &&
                builder.contains("recencyTimestamp = maxOf(")
        )
        assertTrue(
            "the TMDB id is carried: twins and Upcoming key on it",
            builder.contains("tmdbId = detail?.id")
        )
        assertTrue(
            "the zombie gate is the shared one",
            builder.contains("dropsZombieCard(")
        )
        assertTrue(
            "next-air is repaired before Upcoming reads it",
            builder.contains("nextAirForResolvedTarget(")
        )
        assertTrue(
            "a caught-up show is dropped here too",
            builder.contains("resolvedTarget.isCaughtUpByTotals()")
        )
        assertTrue(
            "and an unresolved show is no card at all",
            builder.contains("?: return null")
        )
    }

    @Test
    fun `BingeCat's plays reach the watched union without a second read`() {
        val vm = viewModel()
        val preload = slice(
            vm,
            "private suspend fun preloadWatchedEpisodeStateForShow(",
            "\n    private"
        )
        assertTrue(
            "the preload takes the read the leg already made",
            preload.contains("bingeCatHistory: BingeCatHistoryRead? = null")
        )
        assertTrue(
            "this show's episodes come out of that snapshot",
            preload.contains("effectiveBingeCatHistory.snapshot.watchedEpisodesFor(showParentIds)")
        )
        assertTrue(
            "a failed read is no evidence, marked like a failed tracker read",
            preload.contains("BingeCatHistoryRead.Failed ->") &&
                preload.contains("trackerReadFailed = true")
        )
        assertTrue(
            "and nothing is read here: the snapshot is the read",
            !preload.contains("watchedHistorySnapshot()")
        )
        assertTrue(
            "the four trackers' sets are one union",
            preload.contains("traktCompletedEpisodes +") &&
                preload.contains("bingeCatCompletedEpisodes")
        )
        assertTrue(
            "the leg hands its snapshot to each card's preload",
            vm.contains("val history = BingeCatHistoryRead.Read(snapshot)") &&
                vm.contains("bingeCatHistory = history")
        )
    }

    @Test
    fun `the authority gains no BingeCat value`() {
        assertTrue(
            "BingeCat is a card source, not a resume authority",
            source(RESUME_SOURCE_ENUM).contains("BINGECAT")
        )
        assertFalse(
            "and the viewer is never offered it as one",
            source(RESUME_AUTHORITY).contains("BINGECAT")
        )
    }

    // ── the MAL leg (spec 2026-11-29, G4) ──────────────────────────────────

    @Test
    fun `the MAL leg is the third anime launch, read from MAL's own list`() {
        val launch = malLaunch()

        assertTrue(
            "one card per in-progress anime, built by the shared loader",
            launch.contains("loadAnimeUpNextItems(") &&
                launch.contains(
                    "com.kennyb1201.kbstream.data.mal.MalLegs.readMyList(getApplication())"
                ) &&
                launch.contains("idPrefix = \"mal:next:\",") &&
                launch.contains("resumeSource = ResumeSource.MAL,") &&
                launch.contains("diagSource = \"mal\"")
        )
        assertTrue(
            "it arrives in its own slot, and a failed read preserves that slot",
            launch.contains("arrivals.arrive(TrackerFeed.MAL, result.items)") &&
                launch.contains("arrivals.arrive(TrackerFeed.MAL, emptyList())") &&
                launch.contains("MAL next-up failed; preserving existing Up Next data")
        )
        assertFalse(
            "the resume authority must not decide whether a feed is read",
            launch.contains("ResumeAuthority")
        )
        assertEquals(
            "one launch and one arrive per answer branch: a single writer for the slot",
            1,
            launch.split("launch {").size - 1
        )
        assertEquals(2, launch.split("arrivals.arrive(").size - 1)
    }

    @Test
    fun `the MAL feed is mapped and appended last in the merge`() {
        val arrivals = source(ARRIVALS)
        assertTrue(
            "a MAL card seeded from the on-screen rail keeps its slot on the " +
                "local-first publish",
            arrivals.contains("ResumeSource.MAL -> TrackerFeed.MAL")
        )
        assertTrue(
            "appended after every feed that merged before it, so no existing card moves",
            arrivals.contains(
                "TrackerFeed.ANILIST,\n            TrackerFeed.KITSU,\n            TrackerFeed.MAL"
            )
        )
        assertFalse(
            "and the viewer is never offered MAL as a resume authority",
            source(RESUME_AUTHORITY).contains("MAL")
        )
    }

    @Test
    fun `the merge order keeps the older feeds first`() {
        assertTrue(
            "BingeCat is appended last",
            source(ARRIVALS).contains(
                "TrackerFeed.SIMKL,\n            TrackerFeed.MDBLIST,\n            TrackerFeed.TRAKT,\n            TrackerFeed.BINGECAT"
            )
        )
        assertTrue(
            "and each feed is seeded from its own previous cards",
            source(ARRIVALS).contains("card.resumeSource.toTrackerFeed()")
        )
    }

    // ── helpers ────────────────────────────────────────────────────────────

    private fun card(id: String, parentId: String? = "tt123") = UpNextItem(
        id = id,
        title = "A Show",
        poster = null,
        badge = UpNextBadge.NEXT_UP,
        parentId = parentId,
        parentType = "series",
        season = 1,
        episode = 2,
        resumeSource = if (id.startsWith("history:")) {
            ResumeSource.LOCAL
        } else {
            ResumeSource.TRAKT
        }
    )

    // ── spec 2026-11-29 (G8): Simkl's two privileges levelled ───────────

    @Test
    fun `the Simkl builder drops a caught-up card, Continue Watching only`() {
        val builder = simklBuilder()

        assertTrue(
            "the flag defaults to KEEP: the Upcoming caller builds caught-up " +
                "candidates on purpose and must keep its cards",
            builder.contains("dropWhenCaughtUp: Boolean = false")
        )
        assertEquals(
            "four gates plus the verdict label, all behind the flag",
            5,
            builder.split("if (dropWhenCaughtUp").size - 1
        )
        assertTrue(
            "gate 1 is resolver-null, the answer the walk gives only for a show " +
                "it counted",
            builder.contains("resolvedTarget == null") &&
                builder.contains("gate = \"resolver-null\"") &&
                builder.contains("if (dropWhenCaughtUp) {")
        )
        assertTrue(
            "gate 2 is the shared builder's own call, on the same type: the " +
                "common Simkl shape (a hint, so the resolver answers a pair)",
            builder.contains(
                "if (dropWhenCaughtUp && resolvedTarget.isCaughtUpByTotals())"
            ) && builder.contains("gate = \"caught-up\"")
        )
        assertTrue(
            "the default path still builds: the pair stays Simkl's own and the " +
                "captured air info still rides the card",
            builder.contains("nextEpisodeAir = capturedNextAirInfo")
        )
    }

    @Test
    fun `only the Continue Watching loader passes the flag`() {
        assertTrue(
            "the CW loader asks for the gates",
            simklLoader().contains("dropWhenCaughtUp = true")
        )
        val upcoming = caughtUpUpcomingLoader()
        assertTrue(
            "the Upcoming caller still calls the builder with the item alone",
            upcoming.contains("buildSimklUpNextItem(candidate)")
        )
        assertFalse(
            "and passes no flag: its candidates exist to reach Upcoming",
            upcoming.contains("dropWhenCaughtUp")
        )
    }

    @Test
    fun `an in-progress Simkl row cannot trip either gate`() {
        // The no-carve-out proof (G8): a playback row with progress > 0 whose
        // episode is still unwatched. Gate 1 needs a NULL hint, which a playback
        // row never has; gate 2 needs the totals to say every aired episode is
        // watched, and "watched < total" is the in-progress definition.
        assertFalse(
            "gate 1: the row carries its own pair",
            hasNothingLeftToWatch(
                simklSeason = 2,
                simklEpisode = 3,
                watchedAiredEpisodes = 9,
                totalAiredEpisodes = 16
            )
        )
        assertFalse(
            "gate 2: nine of sixteen watched is a backlog, not a finish",
            ResolvedHomeSeriesTarget(
                season = 2,
                episode = 3,
                episodesWatched = 9,
                episodesTotal = 16
            ).isCaughtUpByTotals()
        )
        assertTrue(
            "and once every aired episode IS watched, gate 2 does fire - that is " +
                "the stale playback row F3 is for",
            ResolvedHomeSeriesTarget(
                season = 2,
                episode = 3,
                episodesWatched = 16,
                episodesTotal = 16
            ).isCaughtUpByTotals()
        )
        assertFalse(
            "null totals keep the card: an unreadable state proves nothing",
            ResolvedHomeSeriesTarget(season = 2, episode = 3, episodesWatched = null)
                .isCaughtUpByTotals()
        )
    }

    @Test
    fun `a gated Simkl card leaves a diagnostic naming its gate`() {
        val line =
            upNextSimklGateDiagLine(
                sourceId = "tt1234567",
                title = "Kestrel Point",
                season = 4,
                episode = 10,
                gate = "caught-up"
            )

        assertTrue("the gate that fired", line.contains("gate=caught-up"))
        assertTrue("the title", line.contains("title='Kestrel Point'"))
        assertTrue("Simkl's own pair", line.contains("pair=4/10"))
        assertTrue("and the verdict", line.contains("-> drop"))
        assertTrue(
            "the line lives beside the zombie line it copies",
            source(HOME_UP_NEXT).contains("internal fun upNextSimklGateDiagLine(")
        )
        assertTrue(
            "and every gate logs one: no drop without a line naming it",
            2 == simklBuilder().split("upNextSimklGateDiagLine(").size - 1
        )
    }

    private companion object {
        const val VIEW_MODEL = "com/kennyb1201/kbstream/ui/home/HomeViewModel.kt"
        const val ARRIVALS = "com/kennyb1201/kbstream/ui/home/ContinueWatchingArrivals.kt"
        const val RESUME_SOURCE_ENUM = "com/kennyb1201/kbstream/ui/home/HomeUpNext.kt"
        const val RESUME_AUTHORITY = "com/kennyb1201/kbstream/data/settings/ResumeAuthority.kt"
        const val HOME_UP_NEXT = "com/kennyb1201/kbstream/ui/home/HomeUpNext.kt"
    }
}
