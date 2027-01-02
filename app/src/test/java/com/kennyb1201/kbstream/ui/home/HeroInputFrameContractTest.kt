package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The hero switch, the walk decode and the launch reconcile, pinned where a JVM
 * test can see them (spec 2026-12-11, F1-F5).
 *
 * The pure rules are unit-tested (RailReconcilePlanTest, HeroArtWarmCacheTest,
 * HeroLaneWorkTraceTest). What is left is the wiring the 6898 paste measured:
 * the settle publishing a known URL before any leg answers, the immediate-next
 * card's decode inside the walk, tile warms standing aside, and the reconcile
 * reading its sources in parallel from this process's own answers.
 */
class HeroInputFrameContractTest {

    private val vm: String by lazy { read(VM) }
    private val lane: String by lazy { read(LANE) }
    private val art: String by lazy { read(ART_REPO) }
    private val reconcile: String by lazy { read(RECONCILE) }
    private val diagnostics: String by lazy { read(DIAGNOSTICS) }
    private val sync: String by lazy { read(SYNC) }

    // ── F1: the settle publishes what it already knows ─────────────────────

    @Test
    fun `the hero publishes a known backdrop before any leg is awaited`() {
        val settle = vm.indexOf("HeroSwitchTrace.settled(switchKey)")
        val firstPublish = vm.indexOf("val knownBackdrop = heroFirstBackdrop(")
        val scope = vm.indexOf("coroutineScope {", firstPublish)
        assertTrue("the settle is recorded first", settle >= 0)
        assertTrue("the known art is computed at the settle", firstPublish > settle)
        assertTrue(
            "and published before a single leg is started, or the switch waits anyway: " +
                "resolveP50 was 596ms with drawP50 at 29",
            scope > firstPublish
        )
        assertTrue(
            "the known URL is a guarded publish, and it stops the resolve clock",
            // Batch C of the hero row-lag fix (2026-12-18): every publish stage
            // now checks the hero request generation and focused key first.
            vm.contains("heroRequestGuard.publish(request, switchKey) {") &&
                vm.contains("_heroBackdropUrl.value = value") &&
                vm.contains("if (knownBackdrop != null) HeroSwitchTrace.resolved(switchKey)")
        )
    }

    @Test
    fun `a tt card resolves art from its own warm id instead of the enriched detail`() {
        val leg = vm.substringAfter("val artworkDeferred = async {")
            .substringBefore("// Early publish:")
        assertTrue(
            "the warm cache's tmdb id is asked before the detail's: $leg",
            leg.indexOf("HeroArtWarmCache.peek(requestedId, requestedType)?.tmdbId") in
                0 until leg.indexOf("tmdbDetailDeferred.await()?.id")
        )
        assertTrue(
            "and the prefetch does the same, so a walked-past card warms without a detail",
            vm.contains("val knownTmdbId = HeroArtWarmCache.peek(item.id, item.type)?.tmdbId")
        )
    }

    @Test
    fun `the artwork repository answers a lock-free peek`() {
        assertTrue(
            "a plain concurrent map is filed on every answer",
            art.contains("private val publishedArt = ConcurrentHashMap<String, HeroArtwork>()") &&
                art.contains("return published(key, artwork)")
        )
        assertTrue(
            "and peek reads it without a mutex, a DAO or a request",
            art.contains("fun peek(type: String, tmdbId: Int?): HeroArtwork?") &&
                art.contains("return publishedArt[\"\${TmdbLanguage.logoCacheTag()}:\${heroMediaType(type)}:\$id\"]")
        )
    }

    // ── F3: the walk's immediate next card, and only that card ─────────────

    @Test
    fun `the walk-ahead decodes the immediate next card and cancels a crossed one`() {
        val body = vm.substringAfter("private fun warmHeroWalkAhead(item: MetaPreview, forwardDirection: Boolean) {")
            .substringBefore("private fun warmHeroLookahead(item: MetaPreview) {")
        assertTrue(
            "the next card's decode is no longer refused while the walk is open (skippedWalk=63)",
            !body.contains("val decodeNext = !walkOpen")
        )
        assertTrue(
            "it is the forward window's first card and one at a time",
            body.contains("val next = ahead.first()") &&
                body.contains("heroNextBitmapInFlight.add(nextKey)")
        )
        assertTrue(
            "and the previous arrival's job is cancelled, so a crossed card never queues",
            body.contains("heroWalkAheadJob?.cancel()") &&
                body.contains("heroWalkAheadJob = viewModelScope.launch {")
        )
        assertTrue(
            "the speculative decode stands aside for a resolving hero",
            body.contains("awaitHeroIdle(\"walk-ahead\")")
        )
    }

    @Test
    fun `the settle warm starts at once when the URL is already known`() {
        val warm = vm.substringAfter("private fun warmHeroLookahead(item: MetaPreview) {")
        assertTrue(
            "a known URL leaves the hero's resolve nothing to beat, so the delay is skipped",
            warm.contains("val urlKnown = !HeroArtWarmCache.peek(item.id, item.type)?.backdropUrl.isNullOrBlank()") &&
                warm.contains("if (!urlKnown) delay(HERO_WARM_AFTER_ART_MS)")
        )
    }

    // ── F2/F4: tile warms wait, and every wait is named ────────────────────

    @Test
    fun `tile warms stand aside for a hero and for a walk`() {
        val tiles = vm.substringAfter("private fun warmRailTiles(item: MetaPreview) {")
        assertTrue(
            "the warp asks the lane, with a name the paste reads",
            tiles.contains("awaitHeroIdle(\"rail-tiles\")")
        )
        assertTrue(
            "and the walk gate, before it takes a decode or a disk read",
            tiles.indexOf("walkQuiet.awaitQuiet()") in 0 until tiles.indexOf("neighbours.map { next ->")
        )
    }

    @Test
    fun `the lane records the pass and the bypass`() {
        assertTrue(
            "a named wait records itself and whether the bound was hit",
            lane.contains("suspend fun awaitIdleFor(pass: String, maxWaitMs: Long = HERO_LANE_MAX_WAIT_MS)") &&
                lane.contains("HeroLaneWorkTrace\n            .noteWait(pass,") &&
                lane.contains("HeroLaneWorkTrace.noteBypass(pass)")
        )
        assertTrue(
            "and the report prints it: which pass, how long, who went anyway",
            diagnostics.contains("HeroLaneWorkTrace.line()?.let { report.appendLine(it) }")
        )
    }

    // ── F5: the reconcile, parallel and cached ─────────────────────────────

    @Test
    fun `the sources read in parallel, bounded`() {
        assertTrue(
            "each source is its own job behind one semaphore",
            reconcile.contains("private const val SOURCE_FANOUT = 3") &&
                reconcile.contains("kotlinx.coroutines.sync.Semaphore(SOURCE_FANOUT)")
        )
        assertTrue(
            "the pass no longer reads them one after another: no source adds its own yield " +
                "to a running counter in the sequential shape",
            !reconcile.contains("if (LibrarySource.TRAKT_LIST.name in wanted) {\n            stoodAsideMs += yieldToWalk()")
        )
        assertTrue(
            "and each source asks the hero lane by name before it reads",
            reconcile.contains("awaitIdleFor(\"reconcile\")")
        )
    }

    @Test
    fun `an answer this process already has is not asked for again`() {
        assertTrue(
            "the cache is read before the network",
            reconcile.contains("name to RailReconcileCache.cached(name, nowMs)") &&
                reconcile.contains("RailReconcileCache.put(name, rows, System.currentTimeMillis())")
        )
        assertTrue(
            "a clean pass marks the pins it checked, so the next one may skip",
            reconcile.contains("RailReconcileCache.markClean(")
        )
        assertTrue(
            "a BingeCat snapshot with a complete lists leg inside the TTL is reused",
            reconcile.contains("val reusable = cachedSnapshot != null") &&
                reconcile.contains("if (reusable) {") &&
                reconcile.contains("bingecat.cachedSnapshot()")
        )
    }

    @Test
    fun `a skip is the only case that does not read, and it is named`() {
        assertTrue(
            "the skip is asked before the settle, so it costs no delay either",
            reconcile.contains("RailReconcileCache.shouldSkip(")
        )
        assertTrue(
            "and it is reported as skipped=clean rather than as a zeroed pass",
            reconcile.contains("skipped = true")
        )
        assertTrue(
            "the per-source lines are printed beside the pass",
            diagnostics.contains("RailReconcileTrace.sourceLines().forEach { report.appendLine(it) }")
        )
        assertTrue(
            "an adopted pin set invalidates the skip",
            sync.contains("RailReconcileCache\n            .noteAdoption(System.currentTimeMillis())")
        )
    }

    @Test
    fun `the prune guards are untouched by the faster pass`() {
        assertTrue(
            "a filtered-to-empty BingeCat answer is still unanswered, not an empty account",
            reconcile.contains("if (rows.isEmpty() && raw.isNotEmpty()) return null")
        )
        assertTrue(
            "a source that did not answer is still absent from the live set",
            reconcile.contains("if (rows == null) \"skip\" else \"net\"") &&
                reconcile.contains("answer?.get(name)")
        )
        assertTrue(
            "and the store's guarded reconcile is still the one writer",
            reconcile.contains("LibraryHomeRails.reconcilePins(appContext, read.bySource)")
        )
    }

    private fun read(path: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val file = File(dir, "${prefix}src/main/java/$path")
                if (file.isFile) return file.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source not found: $path")
    }

    private companion object {
        const val BASE = "com/kennyb1201/kbstream"
        const val VM = "$BASE/ui/home/HomeViewModel.kt"
        const val LANE = "$BASE/ui/home/HeroLane.kt"
        const val ART_REPO = "$BASE/data/tmdb/TmdbHeroArtworkRepository.kt"
        const val RECONCILE = "$BASE/data/library/LibraryHomeRailReconcile.kt"
        const val DIAGNOSTICS = "$BASE/data/reporting/Diagnostics.kt"
        const val SYNC = "$BASE/data/sync/SyncPrefsPayload.kt"
    }
}
