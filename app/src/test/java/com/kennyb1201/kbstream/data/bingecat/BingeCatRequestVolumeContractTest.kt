package com.kennyb1201.kbstream.data.bingecat

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The BingeCat request cut (spec 2026-11-30, F0-F2), pinned at the source.
 *
 * BingeCat's quota is per ACCOUNT and shared by the phone, the TCL and the Fire
 * Stick, and the 19:56 paste on 2026-11-29 shows the account burning it:
 * `bingecat=567` in ~6.2 h, `last_error=429`, on a device that mostly sat on
 * Home. The driver was one function with no cache behind it -
 * [BingeCatRepository.watchedHistorySnapshot] walked the profile's whole watched
 * timeline (1-50 pages) on every Home build, twice, plus once per Detail,
 * Library badge batch and calendar build.
 *
 * Every rule this file pins is a SEQUENCE (what is read before a network call,
 * what a failure serves, what a write invalidates), and this repository cannot
 * run on the JVM - it reads Android prefs and Retrofit. So, exactly like
 * [BingeCatCacheWiringContractTest], the sequence is pinned here: each assertion
 * is one of the ways the old code spent the quota, and each must fail against
 * the pre-change tip.
 */
class BingeCatRequestVolumeContractTest {

    private val repositorySource: String by lazy { read("data/bingecat/BingeCatRepository.kt") }

    private val diskCacheSource: String by lazy { read("data/bingecat/BingeCatCache.kt") }

    private val homeViewModelSource: String by lazy { read("ui/home/HomeViewModel.kt") }

    private val diagnosticsSource: String by lazy { read("data/reporting/Diagnostics.kt") }

    private val repository = normalized(repositorySource)

    /**
     * The walk, up to the helpers that follow it. `servesWatchedHistory` is the
     * first thing after it, so the slice cannot accidentally take `snapshot()`.
     */
    private val walk: String by lazy {
        repository
            .substringAfter("suspend fun watchedHistorySnapshot(")
            .substringBefore("private fun servesWatchedHistory(")
    }

    private val restore: String by lazy {
        repository
            .substringAfter("private fun restoreWatchedHistory(")
            .substringBefore("private suspend fun readWatched(")
    }

    // ── the numbers ───────────────────────────────────────────────────────

    @Test
    fun `the constants the walk reuses are the ones the snapshot already had`() {
        assertTrue(
            "F1.1: no new TTL constant - the walk takes the snapshot's own 30 " +
                "minutes, because the rails consuming it already accept that " +
                "staleness for this account's data",
            repository.contains("const val CACHE_TTL_MS = 30L * 60L * 1_000L")
        )
        assertTrue(
            "F1.3: and the snapshot's 5-minute failure backoff",
            repository.contains("const val FAILURE_BACKOFF_MS = 5L * 60L * 1_000L")
        )
        assertTrue(
            "the page ceiling is untouched",
            repository.contains("private const val MAX_PAGES = 50")
        )
        assertTrue(
            "and so is the page size the audit counted a walk in",
            repository.contains("private const val PAGE_SIZE = 100")
        )
        assertFalse(
            "F1.1 is explicit: 60 minutes is NOT chosen for this walk",
            repository.contains("60L * 60L * 1_000L")
        )
    }

    // ── F1.1 / F1.6: the window, and the m24 refusal ──────────────────────

    @Test
    fun `a walk inside the window answers from the cache without a request`() {
        val cached = squashed(
            "if (!forced && servesWatchedHistory(fresh, mapped, activeProfile, nowMs)) {" +
                " BingeCatLegMeter.record(BingeCatLegMeter.HISTORY_CACHED)" +
                " return fresh?.snapshot }"
        )
        assertTrue(
            "F1.1: the memory copy, then the disk copy, are checked BEFORE the TTL " +
                "and before any request - the snapshot's rule 1, for the same reason",
            walk.contains(
                "val fresh = cachedWatchedHistory ?: restoreWatchedHistory(mapped, activeProfile)"
            )
        )
        assertTrue(
            "and the cache path answers there, counted as historyCached rather than " +
                "as a walk",
            squashed(walk).contains(cached)
        )
        assertTrue(
            "zero network calls on that path: the answer is above the first walk " +
                "record and the first authorizedBody",
            walk.indexOf("return fresh?.snapshot") < walk.indexOf("HISTORY_WALK") &&
                walk.indexOf("return fresh?.snapshot") < walk.indexOf("authorizedBody")
        )
        assertTrue(
            "and after the window the walk runs again - the guard is a TTL, not a " +
                "permanent pin",
            repository.contains(
                "nowMs - record.fetchedAtMs < CACHE_TTL_MS"
            )
        )
    }

    @Test
    fun `a truncated walk is refused and is never stored as the timeline`() {
        assertTrue(
            "F1.6/m24: a walk stopped by a stuck cursor or the page ceiling is " +
                "refused as null - a cached partial timeline would hide cards the " +
                "evidence supports",
            walk.contains("if (truncated) return@withLock null")
        )
        assertTrue(
            "and the refusal happens BEFORE the walk is cached or written to disk",
            walk.indexOf("if (truncated) return@withLock null") <
                walk.indexOf("cachedWatchedHistory = walked") &&
                walk.indexOf("if (truncated) return@withLock null") <
                walk.indexOf("diskCache.writeWatchedHistory(")
        )
        assertTrue(
            "only a complete walk replaces the stored one",
            walk.contains("cachedWatchedHistory = walked") &&
                walk.contains("cacheToken()?.let { diskCache.writeWatchedHistory(it, walked) }")
        )
    }

    // ── F1.2: one walk per window, not one per caller ─────────────────────

    @Test
    fun `concurrent callers share one walk`() {
        assertTrue(
            "F1.2: the walk runs under a working lock, the shape snapshot() uses",
            walk.contains("return watchedHistoryMutex.withLock {")
        )
        assertTrue(
            "and the winner's walk is the loser's answer: the cache is re-read " +
                "INSIDE the lock and re-checked against the TTL there",
            walk.contains(
                "val current = cachedWatchedHistory ?: restoreWatchedHistory(mapped, activeProfile)"
            ) &&
                squashed(walk).contains(
                    squashed(
                        "if (!forced && servesWatchedHistory(current, mapped, activeProfile, nowMs)) {" +
                            " BingeCatLegMeter.record(BingeCatLegMeter.HISTORY_CACHED)" +
                            " return@withLock current?.snapshot }"
                    )
                )
        )
        assertTrue(
            "the lock is the walk's own, so a 50-page walk cannot block a snapshot " +
                "refresh and a four-leg refresh cannot block the walk",
            repository.contains("private val watchedHistoryMutex = Mutex()")
        )
        assertTrue(
            "the Home build's two legs fire together, and one of them must not " +
                "walk while the other's walk is in flight - the lock is taken " +
                "before any page is read",
            walk.indexOf("watchedHistoryMutex.withLock") <
                walk.indexOf("BingeCatLegMeter.record(BingeCatLegMeter.HISTORY_WALK)")
        )
    }

    // ── F1.3: parked or recently failed serves the last good walk ─────────

    @Test
    fun `a parked or failed walk serves the last good walk and never re-fires`() {
        assertTrue(
            "F1.3: the gate that did not exist before - this read had no failure " +
                "clock at all, so a failed walk was re-walked by the very next caller",
            walk.contains("if (!forced && (bingeCatReadParkMs() > 0L || failedRecently(nowMs)))") &&
                walk.contains("return stale?.snapshot")
        )
        assertTrue(
            "a page that did not answer abandons the walk, arms the backoff and " +
                "serves what this device already had",
            walk.contains("diskCache.writeFailureAtMs(nowMs)") &&
                walk.contains("return@withLock kept?.snapshot")
        )
        assertTrue(
            "and what it serves is THIS mapping's and profile's walk only",
            walk.contains(
                "val kept = current?.takeIf { it.mappedId == mapped && it.profileId == activeProfile }"
            )
        )
        assertTrue(
            "a successful walk starts the failure clock over, like the snapshot's",
            walk.contains("diskCache.writeFailureAtMs(0L)")
        )
        assertTrue(
            "with nothing cached the answer is still null - fail-soft unchanged",
            walk.contains("return@withLock kept?.snapshot") &&
                !walk.contains("?: BingeCatWatchedSnapshot(")
        )
    }

    // ── F1.4: a landed local write invalidates the walk ───────────────────

    @Test
    fun `a landed history write drops the walk, and only the landed one`() {
        assertTrue(
            "F1.4: the success arm drops the cached walk beside the snapshot - a " +
                "finished episode is the one event that makes this device's walk " +
                "wrong, and the next Home build must refetch instead of showing " +
                "the pre-write state for up to 30 minutes",
            repository.contains(
                "forgetSnapshot() forgetWatchedHistory() BingeCatTrace.recordWriteSuccess"
            )
        )
        val callSites = Regex("forgetWatchedHistory\\(\\)").findAll(repositorySource).count()
        assertEquals(
            "exactly one CALL (plus its definition): a failed or parked write " +
                "invalidates nothing, and a queued replay invalidates when its own " +
                "attempt lands",
            2,
            callSites
        )
        val rateLimited = normalized(
            repositorySource
                .substringAfter("noteBingeCatWriteRateLimit(")
                .substringBefore("response.code() == 403 ->")
        )
        assertFalse(
            "the 429 arm must not drop the walk: that write did not land",
            rateLimited.contains("forgetWatchedHistory")
        )
        assertTrue(
            "and the drop clears memory AND disk, or the 12-hour-lived record " +
                "would serve the pre-write timeline",
            repository.contains("cachedWatchedHistory = null diskCache.clearWatchedHistory()")
        )
    }

    @Test
    fun `a profile or session change drops the walk, and a token never crosses`() {
        assertTrue(
            "F1.4: a switch/mapping change clears the walk with everything else - " +
                "3957's walk must never paint the kids profile's cards",
            repository.contains(
                "fun forgetCache() { cached = null cachedWatchedHistory = null diskCache.clear() }"
            )
        )
        assertTrue(
            "and the record carries the mapping and app profile it was walked for",
            repository.contains(
                "record.mappedId == mapped && record.profileId == activeProfile"
            )
        )
        assertTrue(
            "the disk record is fingerprinted by the access token it was read with",
            normalized(diskCacheSource)
                .contains("if (stored.tokenFingerprint != fingerprint(token)) return null")
        )
        assertTrue(
            "and a restored record is refused for another mapping or profile",
            restore.contains(
                "if (restored.mappedId != mapped || restored.profileId != activeProfile) return null"
            )
        )
    }

    // ── F1.5: the explicit-refresh door ───────────────────────────────────

    @Test
    fun `force bypasses the window but never the park`() {
        assertTrue(
            "F1.5: force is a parameter on both cached reads (the app had no " +
                "explicit-refresh path for any BingeCat read before this)",
            repository.contains("suspend fun watchedHistorySnapshot(") &&
                walk.contains("force: Boolean = false") &&
                repository.contains("suspend fun snapshot(") &&
                repository.contains("force: Boolean = false")
        )
        assertTrue(
            "and the UI's one refresh press asks for a live read of each kind",
            repository.contains("freshWatchedHistoryRequested = true") &&
                repository.contains("freshSnapshotRequested = true") &&
                repository.contains("fun requestFreshReads()")
        )
        assertTrue(
            "the forced path skips the TTL check...",
            walk.contains("val forced = force || takeFreshWatchedHistoryRequest()") &&
                walk.contains("if (!forced && servesWatchedHistory(")
        )
        assertTrue(
            "...but the park is checked FIRST and outranks it: a forced read while " +
                "parked performs zero requests",
            walk.contains("if (bingeCatReadParkMs() > 0L || (!forced && failedRecently(nowMs)))") &&
                walk.indexOf("if (bingeCatReadParkMs() > 0L || (!forced && failedRecently(nowMs)))") <
                walk.indexOf("BingeCatLegMeter.record(BingeCatLegMeter.HISTORY_WALK)")
        )
        assertTrue(
            "the snapshot's own gate keeps the same shape",
            repository.contains(
                "if (bingeCatReadParkMs() > 0L || (!forced && failedRecently(nowMs)))"
            ) && repository.contains("val forced = force || takeFreshSnapshotRequest()")
        )
    }

    @Test
    fun `Home's explicit refresh is the door that spends the request`() {
        val refreshRails = normalized(
            homeViewModelSource
                .substringAfter("fun refreshRailsOnly()")
                .substringBefore("fun onHomeResumed()")
        )
        assertTrue(
            "F1.5: the RETRY on a failed rail is the one refresh press Home offers, " +
                "so it asks BingeCat for live reads",
            refreshRails.contains("bingecatRepository.requestFreshReads()")
        )
        assertTrue(
            "and it rebuilds the Up Next cycle, or the request would never reach the " +
                "only place the walk is read",
            refreshRails.indexOf("requestFreshReads()") <
                refreshRails.indexOf("_refreshTrigger.value += 1")
        )
        assertTrue(
            "the declared pull-to-refresh does the same, so the two explicit doors " +
                "cannot drift apart",
            normalized(
                homeViewModelSource
                    .substringAfter("fun refreshAllHomeData()")
                    .substringBefore("fun rebuildRailsForActiveProfile()")
            ).contains("bingecatRepository.requestFreshReads()")
        )
    }

    // ── F2.2: the one remaining uncached read on an ordinary visit ────────

    @Test
    fun `a category page is read once per window, per slug and drill`() {
        val category = repository
            .substringAfter("suspend fun publicListsInCategory(")
            .substringBefore("suspend fun searchPublicLists(")
        assertTrue(
            "F2.2: a repeat visit inside 30 minutes performs zero requests - " +
                "drilling back and forth between two categories used to re-fire both",
            category.contains("val stale = cachedCategoryLists[key]") &&
                category.contains("if (stale != null && nowMs - stale.readAtMs < CACHE_TTL_MS)") &&
                category.contains("return BingeCatPublicBrowse.Loaded(stale.cards)")
        )
        assertTrue(
            "the key is the whole question asked: slug, drill and type",
            category.contains(
                "val key = CategoryKey(slug = slug, subcategory = subcategory, type = type)"
            )
        )
        assertTrue(
            "the cache check runs BEFORE the read and its leg counter",
            category.indexOf("return BingeCatPublicBrowse.Loaded(stale.cards)") <
                category.indexOf("BingeCatLegMeter.record(BingeCatLegMeter.PUBLIC_CATEGORY)")
        )
        assertTrue(
            "only an answered page is stored, and a failed refresh still serves the " +
                "cached one instead of emptying the screen",
            category.contains("cachedCategoryLists = cachedCategoryLists +") &&
                category.contains("stale?.let { BingeCatPublicBrowse.Loaded(it.cards) } ?: result")
        )
        assertFalse(
            "F2.2's leave: a typed query is a new question every time, so searches " +
                "stay uncached",
            repository
                .substringAfter("suspend fun searchPublicLists(")
                .substringBefore("suspend fun publicListTitles(")
                .contains("cache")
        )
    }

    // ── F0: the instrument ────────────────────────────────────────────────

    @Test
    fun `the leg counter is incremented at the call sites and rendered`() {
        assertTrue(
            "F0.1: a walk records itself and each page inside it, at the call site " +
                "rather than at the interceptor - the distinction IS the measurement",
            walk.contains("BingeCatLegMeter.record(BingeCatLegMeter.HISTORY_WALK)") &&
                walk.contains("BingeCatLegMeter.record(BingeCatLegMeter.HISTORY_PAGES)")
        )
        assertTrue(
            "and historyPages is counted once per page that actually answered",
            walk.indexOf("BingeCatLegMeter.record(BingeCatLegMeter.HISTORY_PAGES)") <
                walk.indexOf("items += body.items")
        )
        assertTrue(
            "the other legs the audit named are counted too, each at its own site",
            listOf(
                "BingeCatLegMeter.SNAPSHOT)",
                "BingeCatLegMeter.SNAPSHOT_LEGS)",
                "BingeCatLegMeter.LIST_ROWS)",
                "BingeCatLegMeter.LIST_ROWS_PAGES)",
                "BingeCatLegMeter.PUBLIC_CATEGORY)",
                "BingeCatLegMeter.PUBLIC_SEARCH)",
                "BingeCatLegMeter.PUBLIC_PROBE)",
                "BingeCatLegMeter.IMPORT_POLL)",
                "BingeCatLegMeter.WRITES)",
                "BingeCatLegMeter.REFRESH)"
            ).all { leg -> repository.contains(leg) }
        )
        assertTrue(
            "F0.2: the line sits beside `calls:` in the diagnostics report, or a " +
                "baseline paste cannot compare the two",
            diagnosticsSource.contains("calls-bingecat-legs") ||
                diagnosticsSource.contains("BingeCatLegMeter.line()")
        )
        assertTrue(
            "and it is rendered after the per-service total it explains",
            diagnosticsSource.indexOf("ApiCallMeter.line()") <
                diagnosticsSource.indexOf("BingeCatLegMeter.line()")
        )
    }

    @Test
    fun `one cold walk counts a walk and its pages, and the line renders every leg`() {
        BingeCatLegMeter.resetForTest()
        BingeCatLegMeter.record(BingeCatLegMeter.HISTORY_WALK)
        repeat(3) { BingeCatLegMeter.record(BingeCatLegMeter.HISTORY_PAGES) }

        assertEquals(1, BingeCatLegMeter.countOf(BingeCatLegMeter.HISTORY_WALK))
        assertEquals(
            "F0.3's one open question - pages per walk - is this ratio",
            3,
            BingeCatLegMeter.countOf(BingeCatLegMeter.HISTORY_PAGES)
        )
        assertEquals(
            "a cache answer is not a walk",
            0,
            BingeCatLegMeter.countOf(BingeCatLegMeter.HISTORY_CACHED)
        )

        BingeCatLegMeter.record(BingeCatLegMeter.PUBLIC_CATEGORY)
        BingeCatLegMeter.record(BingeCatLegMeter.PUBLIC_PROBE)
        assertEquals(
            "the three public legs render as the one `public=` column the spec names",
            2,
            BingeCatLegMeter.countOf("public")
        )

        val line = BingeCatLegMeter.line()
        assertTrue("the line names itself", line.startsWith("calls-bingecat-legs: "))
        listOf(
            "historyWalk=1",
            "historyPages=3",
            "historyCached=0",
            "snapshot=0",
            "snapshotLegs=0",
            "listRows=0",
            "listRowsPages=0",
            "public=2",
            "importPoll=0",
            "writes=0",
            "refresh=0"
        ).forEach { column ->
            assertTrue("missing $column in: $line", line.contains(column))
        }
        BingeCatLegMeter.resetForTest()
    }

    // ── the legs nobody touched must not have grown a read ────────────────

    @Test
    fun `suppression still reuses the CW leg's walk instead of paging the feed`() {
        val reads = Regex("watchedHistorySnapshot\\(").findAll(homeViewModelSource).count()
        assertEquals(
            "G5's revalidation must reuse `suppressionBingeCatHistory`; a third " +
                "call site would be a read this spec did not pay for",
            2,
            reads
        )
        assertTrue(
            "the Continue Watching leg is still the one that files the snapshot for " +
                "the revalidation",
            normalized(homeViewModelSource)
                .contains("suppressionBingeCatHistory = BingeCatHistoryRead.Read(snapshot)")
        )
    }

    // ── helpers ───────────────────────────────────────────────────────────

    private fun read(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(
                    dir,
                    "${prefix}src/main/java/com/kennyb1201/kbstream/$relative"
                )
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source not found: $relative")
    }

    private fun normalized(text: String): String = text.replace(Regex("\\s+"), " ").trim()

    /** Whitespace gone, and the spaces Kotlin allows after `(` / before `)`. */
    private fun squashed(text: String): String =
        normalized(text).replace("( ", "(").replace(" )", ")")
}
