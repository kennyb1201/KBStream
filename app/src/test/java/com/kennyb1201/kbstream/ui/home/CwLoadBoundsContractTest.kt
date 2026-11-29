package com.kennyb1201.kbstream.ui.home

import java.io.File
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
        val seedAt = pass.indexOf("seedUpNextFromHistory(history, source = \"seed\")")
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
            squash(trace).contains("lines.addLast(\"build=\$buildId t=+\${atMs}ms \$what\")")
        )
        assertTrue(
            "each pass starts its own build",
            squash(viewModel).contains("beginCwBuild()")
        )
        assertTrue(
            "the publish, the first paint and the settle each report",
            squash(viewModel).contains("noteCwPublished(items, source = \"publish\")") &&
                squash(viewModel).contains("fun noteContinueWatchingFirstPaint(") &&
                squash(viewModel).contains("\"artTimeout cards=\$cards art=\$withArt late=\$late\"")
        )
        assertTrue(
            "and the rail reports the paint it actually reached, with its art count",
            squash(home).contains(
                "onFirstPaint?.invoke( cards.size, cards.count { item -> upNextCardHasArt(item) } )"
            )
        )
        assertTrue(
            "the paint must reach the ViewModel above the rail",
            squash(home).contains(
                "onFirstPaint = { cards, withArt -> " +
                    "viewModel.noteContinueWatchingFirstPaint(cards, withArt) }"
            )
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
            squash(viewModel).contains("onCandidates(allCandidates.size)") &&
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
                "val rowsStartedMs = clockMs() val completedRows = try { " +
                    "historyDao.getCompletedSeriesRows()"
            ) &&
                body.contains("val rowsMs = clockMs() - rowsStartedMs")
        )

        assertTrue(
            "S2: the flavor loop is bracketed, and its width is measured too - " +
                "the loop runs over the whole completed history, not the 25-cap",
            body.contains(
                "val flavorStartedMs = clockMs() flavorIds.forEach { rawId -> " +
                    "flavorDetails[rawId] = seriesDetailFor(rawId) }"
            ) &&
                body.contains("val flavorMs = clockMs() - flavorStartedMs")
        )

        assertTrue(
            "S3: both selections sit inside one bracket, opened before the first",
            body.indexOf("val selectStartedMs = clockMs()") in
                0 until body.indexOf("selectLocalNextUpCandidates(")
        )
        assertTrue(
            "S4 is taken OUT of S3, so the two spans cannot swallow each other",
            body.contains(
                "val selectMs = (clockMs() - selectStartedMs - freshRefetchMs)" +
                    ".coerceAtLeast(0)"
            )
        )

        assertTrue(
            "S5: the build phase is bracketed around the whole await",
            body.contains("val buildStartedMs = clockMs() val built = coroutineScope {") &&
                body.contains("buildMs = clockMs() - buildStartedMs")
        )
    }

    @Test
    fun `the returning gate's fresh re-asks are counted and timed`() {
        val body = squash(walk)
        assertTrue(
            "the gate is handed a clock and reports each re-ask as it completes",
            body.contains(
                "max = MAX_RETURNING_SHOW_ITEMS, clockMs = clockMs, " +
                    "onFreshRefetch = { ms -> freshRefetchCount += 1 " +
                    "freshRefetchMs += ms }"
            )
        )
        val gate = squash(
            viewModel.substring(
                viewModel.indexOf("private suspend fun selectReturningShowCandidates("),
                viewModel.indexOf("private suspend fun recordLocallyFinishedShow(")
            )
        )
        assertTrue(
            "and brackets the one call that goes to the network",
            gate.contains(
                "val freshStartedMs = clockMs() val refreshed = " +
                    "seriesDetailFor(group.parentId, forceRefresh = true) " +
                    "onFreshRefetch(clockMs() - freshStartedMs)"
            )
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
                    "seriesDetailLookup(parentId) spans.lookupMs = clockMs() - lookupStartedMs"
            )
        )
        assertTrue(
            "the preload is bracketed around its call",
            builder.indexOf("val preloadStartedMs = clockMs()") in
                0 until builder.indexOf("preloadWatchedEpisodeStateForShow(") &&
                builder.contains("spans.preloadMs = clockMs() - preloadStartedMs")
        )
        assertTrue(
            "the resolver closes after the listing fallback, which is the slow tail",
            builder.contains("spans.resolveStartedMs = clockMs()") &&
                builder.contains("spans.resolveMs = clockMs() - spans.resolveStartedMs")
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
}
