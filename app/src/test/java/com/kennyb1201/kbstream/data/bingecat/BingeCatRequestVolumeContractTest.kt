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
            "F3: the failure backoff is one cache window now - five minutes " +
                "scheduled up to twelve doomed walks an hour on a 429-prone account",
            repository.contains("const val FAILURE_BACKOFF_MS = CACHE_TTL_MS")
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

    /**
     * The ceiling the walk actually had, against the one a real account needs.
     *
     * The 2026-12-10 fire-stick paste: `bingecat walk: pages=50
     * outcome=truncated resumed=1 parked=0 cached=0` beside `local: 6946
     * watched-cache`. Fifty pages at the page size below is 5,000 entries, so a
     * 6,946-entry account filled the budget exactly, was refused as a timeline
     * (m24), and held a place ON the ceiling - which no attempt can advance. It
     * had never cached a history at all.
     *
     * The list walks keep [MAX_PAGES]; only the history walk moves.
     */
    @Test
    fun `the history walk's ceiling clears a real account, and the list walks keep theirs`() {
        val declared = Regex("private const val HISTORY_WALK_MAX_PAGES = (\\d+)")
            .find(repository)?.groupValues?.get(1)?.toIntOrNull()
        assertTrue(
            "the history walk declares its own ceiling in the repository",
            declared != null
        )
        assertTrue(
            "the paste's account needs 70 pages at 100 a page; the ceiling must " +
                "clear it instead of stopping one page short of the end",
            declared!! >= 70
        )
        assertTrue(
            "the list walks keep the original ceiling",
            repository.contains("private const val MAX_PAGES = 50")
        )
    }

    // ── F1.1 / F1.6: the window, and the m24 refusal ──────────────────────

    @Test
    fun `a walk inside the window answers from the cache without a request`() {
        val cached = squashed(
            "if (!forced && servesWatchedHistory(fresh, mapped, activeProfile, nowMs)) {" +
                " BingeCatLegMeter.record(BingeCatLegMeter.HISTORY_CACHED)" +
                " BingeCatWalkTrace.noteServeCached(nowMs - (fresh?.fetchedAtMs ?: nowMs))" +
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
            "zero network calls on that path: the answer is above the call that " +
                "runs the walk and above the first authorizedBody",
            walk.indexOf("return fresh?.snapshot") < walk.indexOf("watchedHistoryWalk.walk(") &&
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
        // It answers null and writes no timeline. Since 2026-12-02 the branch also
        // persists the pages it landed, into the PREFIX record - never into the
        // walked-history one, which is what m24 forbids.
        val truncatedAt = walk.indexOf("BingeCatHistoryWalk.Outcome.Truncated ->")
        val truncatedBranch =
            if (truncatedAt < 0) "" else walk.substring(truncatedAt, minOf(walk.length, truncatedAt + 400))
        assertTrue(
            "F1.6/m24: a walk stopped by a stuck cursor or the page ceiling is " +
                "refused as null - a cached partial timeline would hide cards the " +
                "evidence supports",
            truncatedBranch.contains("null") &&
                !truncatedBranch.contains("cachedWatchedHistory =") &&
                !truncatedBranch.contains("writeWatchedHistory")
        )
        val completeBranch = walk
            .substringAfter("is BingeCatHistoryWalk.Outcome.Complete ->")
            .substringBefore("BingeCatHistoryWalk.Outcome.Failed ->")
        assertTrue(
            "only a complete walk replaces the stored one, and the write is inside " +
                "that branch and no other",
            completeBranch.contains("cachedWatchedHistory = walked") &&
                completeBranch.contains("token?.let { diskCache.writeWatchedHistory(it, walked) }")
        )
        assertTrue(
            "and the failed and truncated branches answer from memory only",
            walk.substringAfter("BingeCatHistoryWalk.Outcome.Failed ->")
                .substringBefore("Outcome.Truncated").contains("serveKept(kept, nowMs)") &&
                !walk.substringAfter("BingeCatHistoryWalk.Outcome.Failed ->")
                    .contains("diskCache.writeFailureAtMs(0L)")
        )
    }

    // ── F1-F3: the walk's retry and resume live in the extracted policy ───

    @Test
    fun `the walk is retried and resumed through the extracted policy`() {
        val policy = normalized(read("data/bingecat/BingeCatHistoryWalk.kt"))

        assertTrue(
            "one policy instance per repository, on the history walk's own ceiling",
            repository.contains(
                "private val watchedHistoryWalk = BingeCatHistoryWalk(maxPages = HISTORY_WALK_MAX_PAGES)"
            )
        )
        assertTrue(
            "the walk supplies the fetch, the park and the cancellable delay",
            walk.contains("watchedHistoryWalk.walk(") &&
                walk.contains("isParked = { bingeCatReadParkMs() > 0L }") &&
                walk.contains("delayFor = { delay(it) }")
        )
        assertTrue(
            "F3 (2026-12-10): and the one walk gate, so its pages stand aside " +
                "while the viewer is moving instead of owning the box",
            walk.contains("standAside = {") &&
                walk.contains("walkQuiet.awaitQuiet()") &&
                policy.contains("standAside()")
        )
        assertFalse(
            "and no cache window: a resume is no longer aged out (`d3debdec3`), so " +
                "the walk is handed no TTL to judge the partial's age by",
            walk.contains("cacheTtlMs =")
        )
        assertTrue(
            "F1: a failed page is retried twice, 1s then 2s, and never into a park",
            policy.contains("DEFAULT_RETRY_DELAYS_MS = listOf(1_000L, 2_000L)") &&
                policy.contains("if (isParked()) return null")
        )
        assertTrue(
            "F2: the partial carries the guards, the cursor and its first landing",
            policy.contains("val cursor: String?") &&
                policy.contains("val pagesFetched: Int") &&
                policy.contains("val firstLandedAtMs: Long") &&
                policy.contains("fun matches(mapped: Long, profile: String?, token: String?)")
        )
        assertTrue(
            "F2: a landed write drops the partial beside the completed walk",
            repository.contains("watchedHistoryWalk.forget()")
        )
    }

    // ── F1.2: one walk per window, not one per caller ─────────────────────

    @Test
    fun `concurrent callers share one walk`() {
        assertTrue(
            "F1.2: the walk runs under a working lock, the shape snapshot() uses",
            walk.contains("= watchedHistoryMutex.withLock {")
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
                            " BingeCatWalkTrace.noteServeCached(" +
                            "nowMs - (current?.fetchedAtMs ?: nowMs))" +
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
                walk.indexOf("watchedHistoryWalk.walk(")
        )
    }

    // ── F1.3: parked or recently failed serves the last good walk ─────────

    @Test
    fun `a parked or failed walk serves the last good walk and never re-fires`() {
        assertTrue(
            "F1.3: the gate that did not exist before - this read had no failure " +
                "clock at all, so a failed walk was re-walked by the very next caller",
            // 2026-12-09 (F4): an unfinished walk's held place, inside its own
            // window, lifts the FAILURE half - finishing a paid walk is not the
            // re-walk this gate exists to stop. The park still answers alone.
            walk.contains(
                "if (!forced && (bingeCatReadParkMs() > 0L || (resumable == null && " +
                    "failedRecently(nowMs))))"
            ) &&
                walk.contains("return serveKept(stale, nowMs)")
        )
        assertTrue(
            "a page that did not answer abandons the walk, arms the backoff and " +
                "serves what this device already had (named as stale, F3 2026-12-13)",
            walk.contains("diskCache.writeFailureAtMs(nowMs)") &&
                walk.contains("serveKept(kept, nowMs)") &&
                walk.contains("BingeCatWalkTrace.noteServeStale(")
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
            walk.contains("return@withLock serveKept(kept, nowMs)") &&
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
            "one CALL per landed path (add and remove), one for the explicit " +
                "history-clear invalidation, plus its definition: a failed or " +
                "parked write invalidates nothing, and a queued replay invalidates " +
                "when its own attempt lands",
            4,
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
            "and the drop clears memory, the partial and disk, or the 12-hour-lived " +
                "record would serve the pre-write timeline",
            repository.contains(
                "cachedWatchedHistory = null watchedHistoryWalk.forget() " +
                    "diskCache.clearWatchedHistory()"
            )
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
                "parked performs zero requests. Since F3 (2026-12-13) the forced door " +
                "is an argument of the one decision, and the decision is taken before " +
                "the walk",
            walk.contains("forced = forced") &&
                walk.contains("readParked = bingeCatReadParkMs() > 0L") &&
                walk.contains("BingeCatWalkServeRules.decide(") &&
                walk.indexOf("BingeCatWalkServeRules.decide(") <
                walk.indexOf("watchedHistoryWalk.walk(")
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
        val policy = normalized(read("data/bingecat/BingeCatHistoryWalk.kt"))
        assertTrue(
            "F0.1: a walk records itself and each page inside it, at the call site " +
                "rather than at the interceptor - the distinction IS the measurement",
            policy.contains("BingeCatLegMeter.record(BingeCatLegMeter.HISTORY_WALK)") &&
                policy.contains("BingeCatLegMeter.record(BingeCatLegMeter.HISTORY_PAGES)")
        )
        assertTrue(
            "and historyPages is counted once per page that actually answered, " +
                "after the fetch and before its items are added",
            policy.indexOf("BingeCatLegMeter.record(BingeCatLegMeter.HISTORY_PAGES)") <
                policy.indexOf("items += body.items")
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
                .contains("val history = BingeCatHistoryRead.Read(snapshot)") &&
                normalized(homeViewModelSource)
                    .contains("suppressionBingeCatHistory = history")
        )
    }

    // ── F5 (2026-12-10): the place survives the process ───────────────────

    /**
     * A restart must continue the walk, not buy it again.
     *
     * The 2026-12-10 field line is `bingecat walk: pages=49 outcome=failed
     * last_error=429` on every launch: the place was memory, the process died,
     * and the next launch paid the same forty-nine pages into the same rate
     * limit. The prefix record already survives a restart - it now carries the
     * cursor and the page count with the pages it holds, and the walk is handed
     * that place before it asks for a page.
     */
    @Test
    fun `a restarted process resumes the walk instead of buying its pages again`() {
        assertTrue(
            "the call reaches the walk through the repository that owns it",
            walk.contains("restoreWalkPlace(mapped, activeProfile, token)") &&
                walk.indexOf("restoreWalkPlace(") < walk.indexOf("watchedHistoryWalk.walk(")
        )
        assertTrue(
            "and the place is written with the pages it belongs to",
            repository.contains("cursor = held.cursor") &&
                repository.contains("pages = held.pagesFetched")
        )
        assertTrue(
            "and a dropped place takes its record with it, so the next launch does " +
                "not seed the same dead cursor",
            walk.substringAfter("BingeCatHistoryWalk.Outcome.Failed ->")
                .substringBefore("Outcome.Truncated")
                .contains("if (watchedHistoryWalk.resume == null)") &&
                walk.contains("diskCache.clearWatchedPrefix()")
        )
        val policy = normalized(read("data/bingecat/BingeCatHistoryWalk.kt"))
        assertTrue(
            "a cursor that stopped answering must not pin this account's walk: the " +
                "place is dropped when its own page fails and no park caused it",
            policy.contains(
                "val deadCursor = carried != null && pages == carried.pagesFetched && !isParked()"
            ) &&
                policy.contains("if (deadCursor) resume = null")
        )
    }

    // ── helpers ───────────────────────────────────────────────────────────

    // ── the pace: a burst earns a refusal (2026-12-13, F4) ────────────────

    @Test
    fun `the history walk waits between pages`() {
        val policy = normalized(read("data/bingecat/BingeCatHistoryWalk.kt"))

        assertTrue(
            "the 17:28 paste asked for 55 pages back to back and was refused: " +
                "`walk: pages=55 outcome=failed parked=1 last_error=429`",
            policy.contains("if (pagesThisRun > 0) delayFor(PAGE_PAUSE_MS)") &&
                policy.contains("const val PAGE_PAUSE_MS = 1_500L")
        )
        assertTrue(
            "and the first page of a run still goes at once, so a resumed walk " +
                "is not twice as slow",
            policy.indexOf("delayFor(PAGE_PAUSE_MS)") <
                policy.indexOf("val body = fetchWithRetry")
        )
        assertTrue(
            "the walk's own duration and the server's Retry-After are on its line, " +
                "because a paced refusal and a burst refusal look the same without them",
            normalized(read("data/bingecat/BingeCatWalkTrace.kt"))
                .contains("retryAfter=\${it}s") &&
                walk.contains("elapsedMs = System.currentTimeMillis() - walkStartedAtMs") &&
                walk.contains("retryAfterSeconds = bingeCatLastRetryAfterSeconds()")
        )
    }

    @Test
    fun `every paged read waits between pages`() {
        assertEquals(
            "the same pause as the history walk, for the same ceiling",
            3,
            repository.split("pacePage(page)").size - 1
        )
        assertTrue(
            "the list walk, the saved-items walk and the lists walk all pay it, " +
                "and the constant is the walk's 1.5s",
            repository.contains("const val LIST_PAGE_PAUSE_MS = 1_500L") &&
                repository.contains("if (page > 1) delay(LIST_PAGE_PAUSE_MS)") &&
                repository.contains(
                    "private suspend fun pacePage(page: Int) { if (page > 1) delay(LIST_PAGE_PAUSE_MS) }"
                )
        )
        assertTrue(
            "a one-page list is as fast as it was: the first page never waits",
            !repository.contains("pacePage(1)")
        )
    }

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
