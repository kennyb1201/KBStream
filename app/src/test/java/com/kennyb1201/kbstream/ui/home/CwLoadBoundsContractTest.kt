package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What bounds a Continue Watching load, and what the paste can say about it.
 *
 * The field report (spec 2026-11-24) is three failures in one sentence - full,
 * three minutes, never - and every link below is silently revertable while the
 * rail still looks right on a warm device:
 *
 *  - the rail seeds from the rows the pass just read, BEFORE the per-row
 *    enrichment, so an empty rail cannot wait for TMDB (F2);
 *  - one row's enrichment cannot hold the whole rail past the cap, and its
 *    fallback is the card the seed already publishes (F3);
 *  - the art memo keeps its hits across builds and drops only its misses, which
 *    is the half the clear existed for (F4);
 *  - the load trace carries a build id per record, and reaches the paste, so
 *    "never loaded" and "loaded without art" stop reading the same (F1);
 *  - the two segments that were measured from the wrong origin - the lock wait
 *    and the snapshot read - are timed on their own now (F5).
 */
class CwLoadBoundsContractTest {

    private val root: File by lazy { findSourceRoot() }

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
        val file = File(root, path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun squash(text: String): String = text.replace(Regex("\\s+"), " ")

    private val viewModel = source("com/kennyb1201/kbstream/ui/home/HomeViewModel.kt")
    private val home = source("com/kennyb1201/kbstream/ui/home/HomeScreen.kt")
    private val upNext = source("com/kennyb1201/kbstream/ui/home/HomeUpNext.kt")
    private val upcomingCaughtUp =
        source("com/kennyb1201/kbstream/ui/home/UpcomingCaughtUp.kt")
    private val ranking = source("com/kennyb1201/kbstream/ui/home/UpNextRanking.kt")
    private val watchHistoryDao =
        source("com/kennyb1201/kbstream/data/history/WatchHistoryDao.kt")

    /** One leg's body, from its declaration to the next documented member. */
    private fun loader(head: String): String =
        squash(viewModel.substringAfter(head).substringBefore("\n    /**"))
    private val diagnostics = source("com/kennyb1201/kbstream/data/reporting/Diagnostics.kt")
    private val trace = source("com/kennyb1201/kbstream/data/reporting/CwLoadTrace.kt")

    /** The upNext pass, from its first line to the fold that ends it. */
    private val pass: String by lazy {
        val start = viewModel.indexOf("private fun observeUpNext()")
        assertTrue("the upNext pass is missing", start >= 0)
        val end = viewModel.indexOf("private suspend fun dropSupersededResumeRows(", start)
        assertTrue("the pass's end is missing", end > start)
        viewModel.substring(start, end)
    }

    // ── F2: the rail paints from the rows, not from the enrichment ─────────

    @Test
    fun `the upNext pass seeds from its own history read before it enriches`() {
        val seedAt = pass.indexOf("seedUpNextFromHistory(history, source = \"seed\", completedRowsSnapshot = completedRowsSnapshot)")
        val enrichAt = pass.indexOf("withTimeoutOrNull(UP_NEXT_ROW_ENRICH_TIMEOUT_MS)")
        assertTrue("the pass does not seed its own rows", seedAt >= 0)
        assertTrue("the per-row enrichment is missing", enrichAt > 0)
        assertTrue(
            "the seed has to land first: the rail is empty until it does",
            seedAt < enrichAt
        )
        assertTrue(
            "and the seed must not clobber a list that is on screen",
            squash(viewModel).contains(
                "if (_upNext.value.isEmpty()) { val seeded = applyContinueWatchingDismissals("
            )
        )
    }

    @Test
    fun `the init seed and the per-pass seed are one function`() {
        assertTrue(
            "the init read hands its rows to the shared seed",
            squash(viewModel).contains(
                "seedUpNextFromHistory(history, source = \"instant\")"
            )
        )
        assertFalse(
            "the card building must not be duplicated back into the init path",
            squash(viewModel).contains(
                "publishInstantUpNextSnapshot() { val visibleHistory = dropSupersededResumeRows"
            )
        )
    }

    // ── F3: one lookup cannot hold the rail ────────────────────────────────

    @Test
    fun `a row's enrichment is capped, and its fallback is the seeded card`() {
        assertTrue(
            "no cap on a row's lookup",
            pass.contains("withTimeoutOrNull(UP_NEXT_ROW_ENRICH_TIMEOUT_MS)")
        )
        assertTrue(
            "a timed-out row keeps a card",
            pass.contains("enriched ?: instantContinueWatchingItem(entry)")
        )
        assertTrue(
            "and the timeout is counted, so a thin card is not read as a TMDB miss",
            pass.contains("PerfTrace.recordCount(\"home.cwRowTimeout\", 1)")
        )
    }

    // ── F4: hits survive a build, misses do not ────────────────────────────

    @Test
    fun `the art memo keeps its hits and drops only its misses`() {
        val build = viewModel.substringAfter("private suspend fun loadRailsInternal(")
        assertFalse(
            "clearing the memo whole is what re-asked TMDB for 108 cards a build",
            build.contains("landscapeLookupMemo.clear()")
        )
        assertTrue(
            "the misses still have to be re-asked (the Wi-Fi-coming-up case)",
            squash(build).contains(
                "landscapeLookupMemo.entries.removeAll { entry -> " +
                    "entry.value.first == null && entry.value.second == null }"
            )
        )
    }

    // ── F1: one load, one timeline, in the paste ───────────────────────────

    @Test
    fun `the load's records carry the build they belong to`() {
        assertTrue(
            "the trace has to key its lines by load",
            squash(trace).contains(
                "lines.addLast(\"build=\$buildId t=+\${atMs}ms \$what\$mark\")"
            )
        )
        assertTrue(
            "and a long span inside one build is named on the line that follows it, " +
                "so the paste says where the load stalled instead of leaving it to be " +
                "subtracted out across two lines",
            squash(trace).contains("val gap = if (buildId == lastBuildId) atMs - lastAtMs else 0L") &&
                squash(trace).contains("val mark = if (gap >= GAP_MS) \" (gap +\${gap}ms)\" else \"\"")
        )
        assertTrue(
            "each pass starts its own build",
            squash(viewModel).contains("beginCwBuild()")
        )
        assertTrue(
            "the publish, the first paint and the settle each report",
            // The call names what changed it since spec 2026-12-08, so the
            // pin is the publish and its source rather than the one-line call.
            squash(viewModel).contains("noteCwPublished(") &&
                // Since spec 2026-12-11 (F3) the source is the leg that caused
                // the publish, not a constant: the default is `publish`.
                squash(viewModel).contains("private fun publishUpNext(") &&
                squash(viewModel).contains("source: String = \"publish\"") &&
                squash(viewModel).contains("fun noteContinueWatchingFirstPaint(") &&
                squash(viewModel).contains("\"artTimeout cards=\$cards art=\$withArt late=\$late\"")
        )
        assertTrue(
            "and the rail reports the paint it actually reached, with its art count",
            squash(home).contains(
                "onFirstPaint?.invoke( cards.size, cards.count { item -> upNextCardHasArt(item) }, composeFacts() )"
            )
        )
        assertTrue(
            "the paint must reach the ViewModel above the rail, with the rail's position " +
                "since spec 2026-12-11 (F1)",
            squash(home).contains(
                "onFirstPaint = { cards, withArt, facts -> " +
                    "viewModel.noteContinueWatchingFirstPaint(cards, withArt, facts) }"
            )
        )
        assertTrue(
            "and the rail reports entering composition too, so `firstPaint` can be " +
                "read as starvation or as a gate - the 0.9.654 paste's 100s is one " +
                "or the other and nothing else on the line says which",
            squash(home).contains("onComposed = { facts -> viewModel.noteContinueWatchingComposed(facts) }") &&
                squash(viewModel).contains("fun noteContinueWatchingComposed(facts: CwComposeFacts") &&
                squash(viewModel).contains("\"railComposed cards=\${_upNext.value.size}\"")
        )
        assertTrue(
            "the art count is the card's own fallback chain, not a second reading",
            squash(upNext).contains(
                "internal fun upNextCardHasArt(item: UpNextItem): Boolean = " +
                    "!(item.episodeThumbnail ?: item.backdrop ?: item.poster).isNullOrBlank()"
            )
        )
    }

    @Test
    fun `the trace reaches COPY DIAGNOSTICS`() {
        assertTrue(
            "a load nobody can read is a load nobody can fix",
            squash(diagnostics).contains(
                "CwLoadTrace.lines().forEach { report.appendLine(\"cwload: \$it\") }"
            )
        )
    }

    // ── F5: the segments, measured from the right origin ───────────────────

    @Test
    fun `the lock wait and the snapshot read are timed apart`() {
        assertTrue(
            "the build's start is before the lock, so a wait for a predecessor is " +
                "indistinguishable from work until it is its own label",
            squash(viewModel).contains("PerfTrace.record( \"home.mutexWait\"")
        )
        assertTrue(
            "the snapshot read runs off the main thread and carries its own duration",
            squash(viewModel).contains("PerfTrace.timedSuspend(\"home.snapshotLoad\") { " +
                "withContext(Dispatchers.Default) { HomeCatalogSnapshot.load(")
        )
        assertTrue(
            "and the catalog order build beside it is timed too",
            squash(viewModel).contains(
                "PerfTrace.timed(\"home.catalogOrder\") { catalogOrderByKey(pendingCatalogs) }"
            )
        )
    }

    // ── F5 (diagnostic, spec 2026-11-28): the local half's two legs ────────

    @Test
    fun `the local half's enrichment and walk are timed apart, and reported once`() {
        val enrichStart = pass.indexOf("val localEnrichStartedMs = cwClockMs()")
        val enrichCall = pass.indexOf("cwLocalItemsIncrementally(")
        val enrichEnd = pass.indexOf(
            "val localEnrichMs = cwClockMs() - localEnrichStartedMs"
        )
        assertTrue(
            "the enrichment leg has to open before the call and close after it",
            enrichStart in 0 until enrichCall && enrichEnd > enrichCall
        )

        val walkStart = pass.indexOf("val walkStartedMs = cwClockMs()")
        val walkCall = pass.indexOf("loadLocalNextUpItems(")
        val walkEnd = pass.indexOf("val walkMs = cwClockMs() - walkStartedMs")
        assertTrue(
            "the walk's leg has to open before its call and close after it",
            walkStart in 0 until walkCall && walkEnd > walkCall
        )

        assertTrue(
            "one line carries both legs, so the tail is attributed by subtraction",
            squash(pass).contains(
                "\"localNextUp enrich=+\${localEnrichMs}ms \" + " +
                    "\"walk=+\${walkMs}ms candidates=\$localCandidateCount \""
            )
        )
        assertTrue(
            "and the walk's width comes from the walk, not from the rows it was given",
            squash(viewModel).contains("onCandidates(candidates.size)") &&
                squash(viewModel).contains("onCandidates: (Int) -> Unit = {}")
        )

        val line = pass.indexOf("\"localNextUp enrich")
        val slot = pass.indexOf("\"nextupSlot seeded=")
        assertTrue(
            "the leg closes at the slot note it is read beside, never after it",
            line in 0 until slot
        )
    }

    // ── F1 (walk breakdown, spec 2026-11-28): where inside the walk ────────
    //
    // The F5 line above names the walk as the tail's holder on a 31.8s paste
    // (cold 25.7s, warm 8.2s at an identical candidate count) and nothing inside
    // it. These pin the five spans, the S4 split, the slowest-3 and the widths
    // the read needs to tell a WIDTH story from a LOOKUP story.

    /** The walk's own body, from its signature to the breakdown's data class. */
    private val walk: String by lazy {
        val start = viewModel.indexOf("private suspend fun loadLocalNextUpItems(")
        val end = viewModel.indexOf("private data class LocalNextUpWalk(", start)
        assertTrue("the walk is missing", start >= 0)
        assertTrue("the walk's end is missing", end > start)
        viewModel.substring(start, end)
    }

    @Test
    fun `every span of the walk is bracketed on the caller's clock`() {
        val body = squash(walk)

        assertTrue(
            "S1: the rows read is bracketed and its row count is the input width",
            body.contains(
                "val rowsStartedMs = clockMs() val completedRows = " +
                    "if (completedRowsSnapshot != null)"
            ) &&
                body.contains("historyDao.getCompletedSeriesRows()") &&
                body.contains("val rowsMs = clockMs() - rowsStartedMs")
        )

        assertTrue(
            "S2: the flavor pass is bracketed, and its width is measured too - " +
                "the pass runs over the whole completed history, not a capped selection",
            body.contains("val flavorStartedMs = clockMs()") &&
                // 2026-12-09 (F3): the pass fans out; the bracket and the width
                // are the rule these pin, not the sequencing. 2026-12-11 (F3 of
                // the 6880 report): it fans out over the ids the persisted map
                // could not answer, and stands aside at each one.
                body.contains("val flavorStartedMs = clockMs()") &&
                body.contains("coroutineScope { unresolvedFlavorIds .map { rawId -> async {") &&
                body.contains("awaitHeroIdle() yieldToWalk() rawId to seriesDetailLookup(rawId)") &&
                body.contains(".awaitAll() .forEach { (rawId, lookup) ->") &&
                body.contains("flavorTmdbIds[rawId] = tmdbId") &&
                body.contains("val flavorMs = clockMs() - flavorStartedMs")
        )

        assertTrue(
            "S3: both selections sit inside one bracket, opened before the first",
            body.indexOf("val selectStartedMs = clockMs()") in
                0 until body.indexOf("selectLocalNextUpCandidates(")
        )
        assertTrue(
            "S3 is pure: selection makes no network call, so there is no S4 to " +
                "take out of it any more (spec 2026-11-29 moved the re-asks " +
                "into the build)",
            body.contains("val selectMs = clockMs() - selectStartedMs")
        )

        assertTrue(
            "S5: the build phase is bracketed around the whole await",
            body.contains("val buildStartedMs = clockMs()") &&
                body.contains("val results = arrayOfNulls<UpNextItem>(candidates.size)") &&
                body.indexOf("val results = arrayOfNulls<UpNextItem>(candidates.size)") in
                body.indexOf("val buildStartedMs = clockMs()") until
                body.indexOf("coroutineScope {", body.indexOf("val buildStartedMs = clockMs()")) &&
                body.contains("val built = results.filterNotNull()") &&
                body.contains("buildMs = clockMs() - buildStartedMs")
        )
    }

    @Test
    fun `the stale-verdict re-asks are counted, timed and bounded`() {
        val body = squash(walk)
        assertTrue(
            "the walk opens ONE budget for the whole pass, at the old returning bound",
            body.contains(
                "val freshRefetches = FinishedVerdictRefetches(" +
                    "RETURNING_FRESH_REFETCH_ATTEMPTS)"
            )
        )
        assertTrue(
            "hands it to every build, so the bound is per walk and not per candidate",
            body.contains("freshRefetches = freshRefetches")
        )
        assertTrue(
            "and reports the attempts and what they cost on the breakdown",
            body.contains("returningFreshCount = freshRefetches.attemptsMade") &&
                body.contains("returningFreshMs = freshRefetches.totalMsSpent")
        )

        val budget = squash(
            viewModel.substring(
                viewModel.indexOf("private class FinishedVerdictRefetches("),
                viewModel.indexOf("private class LocalNextUpBuildSpans {")
            )
        )
        assertTrue(
            "an attempt is counted BEFORE the ask, so a dead network cannot spin the walk",
            budget.contains("if (attempts >= limit) {") &&
                budget.contains("attempts += 1") &&
                budget.indexOf("attempts += 1") < budget.indexOf("true")
        )
        assertTrue(
            "and the counter is shared safely across the concurrent builds",
            budget.contains("synchronized(lock)")
        )

        val reask = squash(
            viewModel.substring(
                viewModel.indexOf("private suspend fun finishedVerdictIsStale("),
                viewModel.indexOf("private suspend fun buildLocalNextUpItem(")
            )
        )
        assertTrue(
            "the one call that goes to the network is bracketed on the walk's clock",
            reask.contains("val startedMs = clockMs()") &&
                reask.contains("freshRefetches.record(clockMs() - startedMs)") &&
                reask.indexOf("val startedMs = clockMs()") <
                reask.indexOf("freshRefetches.record(clockMs() - startedMs)")
        )
        assertTrue(
            "only a detail that HAD a verdict is re-asked: a miss is not a finished verdict",
            reask.contains("val cachedLastAired = cachedDetail.lastEpisodeToAir ?: return false")
        )
        assertTrue(
            "a failed re-fetch keeps the cached verdict",
            reask.contains("val freshLastAired = fresh?.lastEpisodeToAir ?: return false")
        )
        assertTrue(
            "and one attempt per candidate, never a loop",
            reask.contains("if (reaskedAlready) return false")
        )

        val builder = squash(
            viewModel.substring(
                viewModel.indexOf("private suspend fun buildLocalNextUpItem("),
                viewModel.indexOf("private suspend fun resolveEpisodeAfterCompletedRow(")
            )
        )
        assertEquals(
            "both finished verdicts ask - the resolver's null and the " +
                "latest-aired-watched drop",
            2,
            builder.split("finishedVerdictIsStale(").size - 1
        )
    }

    @Test
    fun `each candidate's three steps are timed, and only the slowest three are kept`() {
        val builder = squash(
            viewModel.substring(
                viewModel.indexOf("private suspend fun buildLocalNextUpItem("),
                viewModel.indexOf("private suspend fun resolveEpisodeAfterCompletedRow(")
            )
        )

        assertTrue(
            "the lookup is bracketed around the call",
            builder.contains(
                "val lookupStartedMs = clockMs() val lookup = " +
                    "seriesDetailLookup(parentId) spans.lookupMs += clockMs() - lookupStartedMs"
            )
        )
        assertTrue(
            "the preload is bracketed around its call",
            builder.indexOf("val preloadStartedMs = clockMs()") in
                0 until builder.indexOf("preloadWatchedEpisodeStateForShow(") &&
                builder.contains("spans.preloadMs += clockMs() - preloadStartedMs")
        )
        assertTrue(
            "the resolver closes after the listing fallback, which is the slow tail",
            builder.contains("spans.resolveStartedMs = clockMs()") &&
                builder.contains("spans.closeResolve(clockMs())")
        )
        assertTrue(
            "F3 (2026-12-13): the spans ADD, because the stale-verdict re-ask " +
                "rebuilds the card through this same function with the same " +
                "accumulator - assigning erased the first attempt, which is how " +
                "`buildSlowest=tt0773264:85619ms` came with a small breakdown",
            builder.contains("spans.lookupMs +=") &&
                builder.contains("spans.preloadMs +=") &&
                // The accumulator's own body is ABOVE the builder, so this half
                // is pinned on the whole file.
                squash(viewModel).contains("resolveMs += (atMs - started).coerceAtLeast(0L)")
        )

        val walkBody = squash(walk)
        assertTrue(
            "a null build is timed too: it still held one of the four permits",
            walkBody.contains(
                "buildTimings += spans.toTiming( parentId = parentId, " +
                    "totalMs = clockMs() - startedMs )"
            ) &&
                walkBody.contains(
                    "slowestBuilds = buildTimings.sortedByDescending { it.totalMs }.take(3)"
                )
        )
        assertTrue(
            "the list is shared across the concurrent builds",
            walkBody.contains(
                "Collections.synchronizedList(mutableListOf<LocalNextUpBuild>())"
            )
        )
    }

    @Test
    fun `the breakdown rides the F5 line, with the widths the read needs`() {
        val line = squash(pass).substringAfter("\"localNextUp enrich")
        listOf(
            "rows=\${walk?.rows ?: 0}",
            "flavors=\${walk?.flavors ?: 0}",
            // 2026-12-11 (F3): how many of those the persisted map answered -
            // the pair a paste needs to tell a cache from a slow network.
            "flavorKnown=\${walk?.flavorKnown ?: 0}",
            "flavorAsked=\${walk?.flavorAsked ?: 0}",
            "rowsMs=\${walk?.rowsMs ?: 0}",
            "flavorMs=\${walk?.flavorMs ?: 0}",
            "selectMs=\${walk?.selectMs ?: 0}",
            "freshAsks=\${walk?.returningFreshCount ?: 0}",
            "returningFreshMs=\${walk?.returningFreshMs ?: 0}",
            "buildMs=\${walk?.buildMs ?: 0}",
            "buildSlowest="
        ).forEach { field ->
            assertTrue("the breakdown line is missing $field", line.contains(field))
        }

        assertTrue(
            "a walk that answered nothing reports zeros rather than failing the " +
                "line outright",
            squash(pass).contains(
                "onCandidates = { localCandidateCount = it }, " +
                    "onWalk = { walk = it }, clockMs = cwClockMs"
            ) &&
                squash(pass).contains("var walk: LocalNextUpWalk? = null")
        )

        assertTrue(
            "each slowest entry is parentId:total(lookup/preload/resolve)",
            squash(viewModel).contains(
                "\"\${build.parentId}:\${build.totalMs}ms(\" + " +
                    "\"\${build.lookupMs}/\${build.preloadMs}/\${build.resolveMs})\""
            )
        )
    }

    // ── spec 2026-11-29: the Continue Watching caps are gone ──────────────
    //
    // Commissioned from the field: "there shouldn't be a cap i was wondering
    // why some of my stuff was missing". Lethal Weapon S1E6 was finished a
    // couple of days ago and had no resume row, so it was purely a next-up
    // card - and it aged out of the 25 newest completions. Every cap on this
    // surface is per leg and every one could drop a title, so each is pinned
    // gone here.

    @Test
    fun `the local selection is unbounded`() {
        assertTrue(
            "the call site passes an unbounded max, so every show the history " +
                "resolves to is a candidate",
            squash(walk).contains("max = Int.MAX_VALUE")
        )
        assertFalse(
            "and the 25 constant is gone from main source, not just unused",
            viewModel.contains("MAX_LOCAL_NEXT_UP_ITEMS") ||
                upNext.contains("MAX_LOCAL_NEXT_UP_ITEMS")
        )
        assertTrue(
            "the cap parameter stays on the pure rule, whose trimming is still " +
                "tested - it just never binds here",
            squash(source("com/kennyb1201/kbstream/ui/home/LocalNextUpRules.kt"))
                .contains("max: Int,")
        )
    }

    @Test
    fun `no tracker leg trims its feed with a count cap`() {
        val legs =
            listOf(
                "MDBList's paused sessions" to
                    "private suspend fun loadMdbListUpNextItems(",
                "MDBList's next-episode leg" to
                    "private suspend fun loadMdbListNextEpisodeUpNextItems(",
                "Trakt's paused sessions" to
                    "private suspend fun loadTraktUpNextItems(",
                "Trakt's next-episode leg" to
                    "private suspend fun loadTraktNextEpisodeUpNextItems("
            )

        // BingeCat is the one leg with a cap now (2026-12-13): its history is
        // newest-first and this account's is 227 shows, which cost 113 seconds
        // of TMDB work on a 1.7GB TV (`cwFeed: feed=BINGECAT arrived=+113544ms
        // cards=227`) for a rail the other four feeds had already filled.
        // Checked below, with the order that makes it a cap on WORK.

        legs.forEach { (name, head) ->
            val body = loader(head)
            assertFalse(
                "$name must not take a cap: a show two legs both know spends no " +
                    "slot and pushes nobody else past a cut",
                body.contains(".take(")
            )
            assertTrue(
                "$name still bounds PARALLELISM, which is not a count",
                body.contains("Semaphore(") || body.contains("buildInRecencyBatches(")
            )
        }

        val bingeCat = loader("private suspend fun loadBingeCatUpNextItems(")
        assertTrue(
            "BingeCat trims the newest shows, before any lookup is built",
            bingeCat.indexOf(".take(MAX_BINGECAT_UP_NEXT_SHOWS)") in 0 until
                bingeCat.indexOf("buildTrackerNextEpisodeUpNextItem(")
        )
        assertTrue(
            "and it still bounds PARALLELISM",
            bingeCat.contains("Semaphore(") || bingeCat.contains("buildInRecencyBatches(")
        )

        assertFalse(
            "and the anime leg has no cap either",
            viewModel.contains("MAX_ANIME_UP_NEXT_ITEMS") ||
                upcomingCaughtUp.contains("MAX_ANIME_UP_NEXT_ITEMS")
        )
    }

    @Test
    fun `the dead Simkl cap is gone`() {
        assertFalse(
            "MAX_SIMKL_UP_NEXT_ITEMS described a cap loadSimklUpNextItems never " +
                "applied - it has no definition and no reference now",
            viewModel.contains("MAX_SIMKL_UP_NEXT_ITEMS")
        )
        assertTrue(
            "and the Simkl leg still maps the whole feed through its bounds",
            loader("private suspend fun loadSimklUpNextItems(").contains("buildInRecencyBatches(") &&
                loader("private suspend fun loadSimklUpNextItems(")
                    .contains("concurrency = MAX_CONCURRENT_SIMKL_UP_NEXT_LOOKUPS")
        )
    }

    @Test
    fun `the returning pass is out of the walk`() {
        assertFalse(
            "nothing appends a separate returning set any more: with no cap, " +
                "those shows are already in the main selection, in recency order",
            squash(walk).contains("selectReturningShowCandidates(")
        )
        assertFalse(
            "and its 10-constant is gone",
            viewModel.contains("MAX_RETURNING_SHOW_ITEMS") ||
                upNext.contains("MAX_RETURNING_SHOW_ITEMS")
        )
        assertTrue(
            "the S4 re-ask it owned is NOT gone: it runs in the build, and its " +
                "bound is the old returning bound as a literal",
            viewModel.contains("finishedVerdictIsStale(") &&
                upNext.contains("RETURNING_FRESH_REFETCH_ATTEMPTS") &&
                upNext.contains("internal const val RETURNING_FRESH_REFETCH_ATTEMPTS =") &&
                upNext.contains("10")
        )
    }

    @Test
    fun `no leg of the rail ends in a count`() {
        assertFalse(
            "the publish takes whatever the merge produced",
            loader("private fun publishUpNext(").contains(".take(")
        )
        assertFalse(
            "and the merge collapses duplicates without a count limit",
            squash(ranking).contains(".take(")
        )
        assertFalse(
            "the seed has no take either, so it paints every resume row",
            loader("private suspend fun seedUpNextFromHistory(").contains(".take(")
        )

        val beforeSnapshot =
            watchHistoryDao.substring(
                0,
                watchHistoryDao.indexOf("suspend fun getContinueWatchingParentsSnapshot()")
            )
        val snapshotQuery = beforeSnapshot.substring(beforeSnapshot.lastIndexOf("@Query"))
        assertFalse(
            "and the resume rows are still uncapped at the source: no LIMIT on " +
                "the snapshot query",
            snapshotQuery.contains("LIMIT")
        )
        assertTrue(
            "one row per show, newest first - the shape the rail reads",
            snapshotQuery.contains("GROUP BY parentId") &&
                snapshotQuery.contains("ORDER BY updatedAt DESC")
        )
    }
}
