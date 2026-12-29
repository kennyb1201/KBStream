package com.kennyb1201.kbstream.data.simkl

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Simkl request cuts (spec 2026-11-30), pinned at the source and - for the
 * leg counter - on the object itself.
 *
 * The problem this spec answers is not a bug in one call: the shared per-account
 * daily quota was spent by volume, and the volume was a 3-minute Continue
 * Watching TTL re-walking up to ten pages of completed shows plus a screen read
 * that force-refreshed the two heaviest library calls on every visit. A wrong
 * number here is invisible until a device answers empty in the afternoon, so the
 * numbers themselves, the cache paths that make them meaningful, the
 * invalidation that keeps them honest, and the counter that proves the saving are
 * all pinned.
 *
 * Source pins, the shape the other Simkl contract tests use: the repository
 * cannot be instantiated without an Android context.
 */
class SimklRequestVolumeContractTest {

    // ── F1: the Continue Watching TTL ───────────────────────────────────────

    @Test
    fun `the feed TTL matches its disk window, and the disk copy is that window`() {
        val repo = normalized(source(REPOSITORY))

        assertTrue(
            "the 3 min TTL was the first refetch driver, and an HOUR was still 48 " +
                "reads a day per device on an allowance the whole ACCOUNT shares " +
                "(2026-12-04: one account at spent=180/200 by lunchtime, this " +
                "process accountable for scr=14 wri=1 of it)",
            repo.contains(
                "private const val CONTINUE_WATCHING_TTL_MS = 6L * 60L * 60L * 1000L"
            )
        )
        assertTrue(
            "the disk TTL is untouched - the memory TTL is the only number that moved",
            repo.contains(
                "private const val CONTINUE_WATCHING_DISK_TTL_MS = 6L * 60L * 60L * 1000L"
            )
        )
        assertTrue(
            "Batch F3: the completed walk has no fixed 10-page cap",
            !repo.contains("MAX_COMPLETED_SHOW_PAGES")
        )
    }

    @Test
    fun `a second read inside the window performs no fetch`() {
        val fetch = section(
            source(REPOSITORY),
            "suspend fun getContinueWatching(",
            "private suspend fun completedShowTallies("
        )
        val gate = fetch.indexOf("cachedContinueWatchingFetchedAt <")
        val ttl = fetch.indexOf("CONTINUE_WATCHING_TTL_MS")
        val network = fetch.indexOf("getPlaybackItems(")

        assertTrue(
            "the memory answer is keyed on the ACCOUNT and the age, and returns " +
                "before anything is fetched",
            squashed(fetch).contains(
                "if (!forceRefresh && cachedContinueWatching != null && " +
                    "cachedContinueWatchingToken == accessToken && " +
                    "System.currentTimeMillis() - cachedContinueWatchingFetchedAt < " +
                    "CONTINUE_WATCHING_TTL_MS) { return cachedContinueWatching.orEmpty() }"
            )
        )
        assertTrue("the age check reads the TTL", gate >= 0 && ttl > gate)
        assertTrue("and it precedes the first network read", gate < network)
        assertTrue(
            "the leg counter is recorded AFTER the caches, so it counts fetches " +
                "rather than Home builds",
            fetch.indexOf("SimklLegMeter.CW_FETCH") > gate
        )
    }

    @Test
    fun `forceRefresh still bypasses the TTL, the disk answer and the park answer`() {
        val fetch = section(
            source(REPOSITORY),
            "suspend fun getContinueWatching(",
            "private suspend fun completedShowTallies("
        )
        val norm = squashed(fetch)

        assertTrue(
            "an explicit refresh is not answered from the memory copy",
            norm.contains(
                "if (!forceRefresh && cachedContinueWatching != null"
            )
        )
        // Rewritten for the disk serve (spec 2026-12-01): the parked branch is
        // still skipped wholesale by an explicit refresh - what changed is that
        // the branch itself now answers memory OR the 6 h disk blob instead of
        // an empty list. The forceRefresh contract is unchanged; the gate is the
        // same one it always was.
        assertTrue(
            "nor from the park answer - a forced caller still skips the parked branch",
            norm.contains("if (!forceRefresh && readsAreParked()) {")
        )
        assertTrue(
            "and that branch serves the disk blob while parked",
            norm.contains("continueWatchingFromDisk(")
        )
        assertTrue(
            "nor from the disk blob",
            norm.contains("if (!forceRefresh && cachedContinueWatching == null)")
        )
        assertTrue(
            "and the Simkl screen's Refresh is the one caller that passes it",
            section(source(SIMKL_VIEW_MODEL), "fun refreshSimklNow()")
                .contains("repository.getContinueWatching(forceRefresh = true)")
        )
    }

    @Test
    fun `the feed is invalidated by a write, and only by a landed one`() {
        val repo = source(REPOSITORY)
        val writes = source(HISTORY_WRITES)

        assertTrue(
            "a successful watched write drops the feed",
            repo.contains("clearContinueWatchingCache()")
        )
        assertTrue(
            "and the tallies with it - a finished show landing in `completed` is " +
                "a write this app performed (DEMOTED since 2026-12-06: the walk " +
                "is the whole completed library and a binge re-paid for it once " +
                "per episode, so the in-process answer keeps answering for a few " +
                "minutes while the disk copy goes)",
            repo.contains("demoteCompletedShowTalliesCache()")
        )
        assertTrue(
            "the invalidation is reached from the write path, not from the " +
                "delete path: clearing tallies on every session delete would " +
                "re-walk up to ten pages, the cost F2 exists to remove",
            !section(
                repo,
                "internal suspend fun clearContinueWatchingCache(",
                "internal fun clearContinueWatchingDiskBlob("
            ).contains("cachedCompletedShowTallies = null")
        )

        // Every call site sits in the SUCCESS branch of its write impl: a failed
        // or parked write landed nothing server-side, so it must clear nothing.
        val callSites = Regex("invalidateWatchedSnapshots\\(\\)").findAll(writes).toList()
        assertTrue("the write impls still invalidate", callSites.isNotEmpty())
        callSites.forEach { match ->
            val before = writes.substring(0, match.range.first)
            assertTrue(
                "invalidateWatchedSnapshots() must only run where the POST " +
                    "succeeded - found an unguarded call",
                before.lastIndexOf("} else {") > before.lastIndexOf("if (!response.isSuccessful)")
            )
        }
    }

    @Test
    fun `a different account never sees this one's feed, and the same account does not refetch`() {
        val repo = normalized(source(REPOSITORY))
        val fetch = section(
            source(REPOSITORY),
            "suspend fun getContinueWatching(",
            "private suspend fun completedShowTallies("
        )

        // 2026-12-04: the key is the ACCOUNT (token), not the local profile. The
        // old rule - owner-stamp the memory answer and drop both caches on every
        // switch - was safe but paid a full feed fetch (playback + watching, and
        // up to ten pages of completed shows) per profile switch. It spent a
        // 200-request day by 12:39 on a home with three Simkl profiles.
        assertTrue(
            "every read compares the token, so raising the TTL cannot make it " +
                "cross ACCOUNTS",
            repo.contains("cachedContinueWatchingToken == accessToken") &&
                repo.contains("cachedCompletedShowTalliesToken == accessToken")
        )
        val switch = section(
            source(REPOSITORY),
            "fun clearTransientCaches() {",
            "INSTANCE?.let"
        )
        assertTrue(
            "the switch no longer drops the account's data - that was the refetch",
            !switch.contains("cachedContinueWatching = null") &&
                !switch.contains("cachedCompletedShowTallies = null")
        )
        assertTrue(
            "but it still bumps the epoch, so a fetch that straddled the switch " +
                "cannot publish over the incoming read",
            switch.contains("bumpContinueWatchingEpoch()")
        )
        assertTrue(
            "and the paths that answer a cache WITHOUT a fresh token check are " +
                "guarded too - a refusal must not hand this account's rows to " +
                "another",
            squashed(fetch).contains(
                "return cachedContinueWatching?.takeIf { " +
                    "cachedContinueWatchingToken == accessToken }.orEmpty()"
            )
        )
        assertTrue(
            "a fetch that straddles the switch refuses to publish either",
            repo.contains("mayPublishCompletedTallies(") &&
                repo.contains("SimklCacheKeys.mayPublishContinueWatchingFetch(")
        )
    }

    // ── F2: the completed tallies ───────────────────────────────────────────

    @Test
    fun `the completed walk is cached for a day and a half-day`() {
        val repo = normalized(source(REPOSITORY))

        assertTrue(
            "12 h memory / 24 h disk: the walk runs about twice a day, not on " +
                "every cold fetch",
            repo.contains(
                "private const val COMPLETED_TALLIES_TTL_MS = 12L * 60L * 60L * 1000L"
            ) && repo.contains(
                "private const val COMPLETED_TALLIES_DISK_TTL_MS = 24L * 60L * 60L * 1000L"
            )
        )
        assertTrue(
            "the two TTLs are the library blob's own raw window, not a guess",
            repo.contains("private const val COMPLETED_TALLIES_DISK_KEY_BASE = \"simkl:completed_tallies\"")
        )
    }

    @Test
    fun `the feed reads the tallies instead of walking`() {
        val repo = source(REPOSITORY)
        val fetch = section(
            repo,
            "suspend fun getContinueWatching(",
            "private suspend fun completedShowTallies("
        )
        val helper = section(
            repo,
            "private suspend fun completedShowTallies(",
            "private fun mayPublishCompletedTallies("
        )

        assertTrue(
            "the walk moved behind the cache",
            normalized(fetch).contains(
                "val completedShows = completedShowTallies( accessToken = accessToken, " +
                    "ownerAtStart = ownerAtStart, fetchedEpoch = epochAtStart )"
            )
        )
        assertTrue(
            "Batch F3: the walk pages to completion; an empty page or the daily " +
                "budget ends it, and a budget stop paints partial",
            normalized(helper).contains("while (true)") &&
                helper.contains("paged.isEmpty()") &&
                helper.contains("SimklDailyBudget.allows(SimklBudgetLeg.CW_TALLIES)") &&
                helper.contains("completed walk partial: complete=false pages=") &&
                helper.contains("stoppedPartial")
        )
        assertTrue(
            "every page it does walk is counted, so a paste can tell F2 landed",
            normalized(helper).contains(
                "SimklLegMeter.record( SimklLegMeter.CW_PAGES )"
            )
        )
        assertTrue(
            "the merged pages are one list, so a warm read is one lookup",
            normalized(repo).contains(
                "private var cachedCompletedShowTallies: List<SimklWatchingShowItem>? = null"
            )
        )
    }

    @Test
    fun `a failed walk publishes nothing`() {
        val helper = section(
            source(REPOSITORY),
            "private suspend fun completedShowTallies(",
            "private fun mayPublishCompletedTallies("
        )

        assertTrue(
            "a failed page throws to the feed's own catch - the walk has no " +
                "catch of its own that could publish a half list",
            !helper.contains("catch (e: Exception)")
        )
        assertTrue(
            "and the publish is behind the owner/generation guard",
            helper.indexOf("mayPublishCompletedTallies(") <
                helper.indexOf("cachedCompletedShowTallies =\n            walked")
        )
    }

    // ── F3: the connect screen's counts ─────────────────────────────────────

    @Test
    fun `watched counts take the cached path, and refresh is the only force`() {
        val counts = section(
            source(READS),
            "suspend fun SimklRepository.getWatchedCountsImpl(",
            "suspend fun SimklRepository.getAccountInfoImpl("
        )
        val norm = normalized(counts)

        assertFalse(
            "the forced shows leg is gone - it was the only read in the app " +
                "that deliberately bypassed a healthy cache",
            norm.contains("forceRefresh = true")
        )
        assertTrue(
            "the shows leg serves the shared blob at its normal TTLs",
            norm.contains(
                "getAllShowItemsCached( accessToken = accessToken, forceRefresh = forceRefresh )"
            )
        )
        assertTrue(
            "the movies leg serves the cached key pair instead of a raw " +
                "all-movies call",
            norm.contains(
                "getCompletedMovieKeysOrNull( accessToken = accessToken, forceRefresh = forceRefresh )"
            ) && !norm.contains("api.getAllMovieItems(")
        )

        val repo = source(REPOSITORY)
        assertTrue(
            "the pair's force flag exists for exactly this caller",
            repo.contains("internal suspend fun getCompletedMovieKeysOrNull(") &&
                repo.contains("forceRefresh: Boolean =\n            false")
        )
        assertTrue(
            "the park gate still leads both legs",
            counts.indexOf("readsAreParked()") in 0 until counts.indexOf("getAllShowItemsCached(") &&
                counts.indexOf("readsAreParked()") in 0 until
                counts.indexOf("getCompletedMovieKeysOrNull(")
        )

        val viewModel = source(SIMKL_VIEW_MODEL)
        assertEquals(
            "only the explicit Refresh forces the counts",
            1,
            Regex("loadWatchedCounts\\(force = true\\)").findAll(viewModel).count()
        )
        assertTrue(
            "screen init, profile switch and connect success take the cached path",
            viewModel.contains("loadWatchedCounts()")
        )
    }

    // ── F4.3: the watchlist reads ───────────────────────────────────────────

    @Test
    fun `the watchlist read is cached on the library blob's window`() {
        val repo = source(REPOSITORY)
        val watchlist = section(
            repo,
            "suspend fun getWatchlistItems()",
            "private fun watchlistItemsFrom("
        )
        val norm = normalized(watchlist)

        assertEquals(
            "the two plantowatch GETs exist once, behind the cache - not once " +
                "per Library render",
            1,
            Regex("api\\.getWatchlistMovies\\(").findAll(repo).count()
        )
        assertTrue(
            "the memory window is the library blob's, not a new constant",
            norm.contains("cachedWatchlistFetchedAt < ALL_SHOW_ITEMS_TTL_MS")
        )
        assertTrue(
            "so is the disk window",
            norm.contains("diskCached.updatedAt < ALL_SHOW_ITEMS_DISK_TTL_MS")
        )
        assertTrue(
            "the cache answer comes before the reads",
            watchlist.indexOf("return WatchlistRead(watchlistItemsFrom(cached))") in
                0 until watchlist.indexOf("api.getWatchlistMovies(")
        )
        assertTrue(
            "a failed leg keeps its own half rather than blanking the list",
            norm.contains("?: previous?.movies") && norm.contains("?: previous?.shows")
        )
        assertTrue(
            "and a switch clears it",
            normalized(source(REPOSITORY)).contains("cachedWatchlistSnapshot = null")
        )
        assertEquals(
            "the app's own add and remove drop the snapshot too, or the row the " +
                "viewer just saved would stay missing for the cache window",
            2,
            Regex("if \\(landed\\) clearWatchlistCache\\(\\)").findAll(repo).count()
        )
    }

    // ── F4.4: the dead endpoints ────────────────────────────────────────────

    @Test
    fun `the two dead endpoints and their models are gone`() {
        val api = source(API)
        val models = source(MODELS)

        assertFalse(
            "getCompletedShowsDetailed had no caller and invited a 'fix' that " +
                "downloads every episode to read a tally",
            api.contains("getCompletedShowsDetailed(")
        )
        assertFalse(
            "getWatchedBulkRaw had no caller either",
            api.contains("getWatchedBulkRaw(")
        )
        listOf(
            "SimklWatchingShowsDetailedResponse",
            "SimklWatchedBulkRequest",
            "SimklWatchedBulkResponse",
            "SimklWatchedLookupMovie",
            "SimklWatchedMovieResult"
        ).forEach { model ->
            assertFalse("$model only existed for a dead endpoint", models.contains(model))
        }
        assertTrue(
            "the slim completed endpoint is still the live one",
            api.contains("suspend fun getCompletedShows(")
        )
    }

    // ── F0: the leg counter ─────────────────────────────────────────────────

    @Test
    fun `the leg counter records and renders in a stable order`() {
        SimklLegMeter.resetForTest()

        SimklLegMeter.record(SimklLegMeter.CW_FETCH)
        SimklLegMeter.record(SimklLegMeter.CW_PAGES)
        SimklLegMeter.record(SimklLegMeter.CW_PAGES)

        assertEquals(1, SimklLegMeter.countOf(SimklLegMeter.CW_FETCH))
        assertEquals(2, SimklLegMeter.countOf(SimklLegMeter.CW_PAGES))
        assertEquals(0, SimklLegMeter.countOf(SimklLegMeter.RATINGS))

        val line = SimklLegMeter.line()
        assertTrue("the prefix names it beside `calls:`", line.startsWith("calls-simkl-legs: "))
        listOf(
            "cwFetch=1",
            "cwPages=2",
            "cwDeletes=0",
            "library=0",
            "counts=0",
            "movies=0",
            "detailPlayback=0",
            "scrobble=0",
            "ratings=0",
            "completions=0",
            "deletes=0"
        ).forEach { part ->
            assertTrue("leg line is missing $part: $line", line.contains(part))
        }

        SimklLegMeter.resetForTest()
        assertEquals(
            "a reset is a fresh process",
            0,
            SimklLegMeter.countOf(SimklLegMeter.CW_FETCH)
        )
    }

    @Test
    fun `every leg the audit named is incremented at its call site`() {
        val repo = source(REPOSITORY)
        val reads = source(READS)
        val writes = source(HISTORY_WRITES)
        val tracking = source(PLAYBACK_TRACKING)
        val ratings = source(RATING_WRITES)
        val resume = source(DETAIL_RESUME)
        val diagnostics = source(DIAGNOSTICS)

        assertTrue(
            "the feed fetch and its pages",
            repo.contains("SimklLegMeter.CW_FETCH") &&
                repo.contains("SimklLegMeter.CW_PAGES")
        )
        assertTrue(
            "the feed's own deletes carry their own leg, so they are not " +
                "double-counted with the rest",
            repo.contains("leg = SimklLegMeter.CW_DELETES") &&
                tracking.contains("leg: String = SimklLegMeter.DELETES")
        )
        assertTrue(
            "the shared library blob",
            repo.contains("SimklLegMeter.LIBRARY")
        )
        assertTrue(
            "the movie-keys pair",
            repo.contains("SimklLegMeter.MOVIES")
        )
        assertTrue(
            "the counts read",
            reads.contains("SimklLegMeter.COUNTS")
        )
        assertTrue(
            "Detail's resume read",
            resume.contains("SimklLegMeter.DETAIL_PLAYBACK")
        )
        assertTrue(
            "scrobbles",
            tracking.contains("SimklLegMeter.SCROBBLE")
        )
        assertTrue(
            "ratings",
            ratings.contains("SimklLegMeter.RATINGS")
        )
        assertTrue(
            "history writes, including the ones a drain replays",
            4 <= Regex("SimklLegMeter.COMPLETIONS").findAll(writes).count()
        )
        assertTrue(
            "and the leg line sits beside the service line in the report",
            diagnostics.contains("SimklLegMeter.line()") &&
                diagnostics.indexOf("ApiCallMeter.line()") <
                diagnostics.indexOf("SimklLegMeter.line()")
        )
    }

    // ── helpers ─────────────────────────────────────────────────────────────

    private fun source(path: String): String =
        File(findMainSourceRoot(), path).readText()

    // ── F5: the reads that were still unbounded (2026-12-06) ────────────

    @Test
    fun `the Detail resume lookup is memoised for twenty minutes`() {
        // One `sync/playback` per title opened after a 60 s memo expired was
        // the app's noisiest read: a browsing session could out-spend the whole
        // Continue Watching day on a display-only resume bar.
        assertTrue(
            "the memo must be minutes, not seconds",
            source(DETAIL_RESUME).contains("SIMKL_PLAYBACK_TTL_MS = 20L * 60L * 1_000L")
        )
    }

    @Test
    fun `the activities answer is shared for ten minutes`() {
        // Ninety seconds bought one request per screen build after it, all
        // evening, to learn that nothing had moved.
        assertTrue(
            source(REPOSITORY).contains("ACTIVITIES_SHARE_TTL_MS = 10L * 60L * 1_000L")
        )
    }

    @Test
    fun `a watched write demotes the tallies instead of re-walking them`() {
        // The walk is the completed library, 1-10 paged reads, and it was paid
        // once per episode a binge marked.
        val repo = source(REPOSITORY)
        assertTrue(
            "the write must demote the answer, not clear it",
            repo.contains("demoteCompletedShowTalliesCache()")
        )
        assertTrue(
            "and the read must honour the grace",
            repo.contains("CompletedTalliesFreshnessRules.mayServeCached(")
        )
        assertFalse(
            "no hard clear of the walk's answer may come back",
            repo.contains("clearCompletedShowTalliesCache(")
        )
    }

    private fun normalized(text: String): String = text.replace(Regex("\\s+"), " ").trim()

    /** [normalized], and tolerant of the newline a wrapped `if (` leaves after
     *  the paren - source pins should read like the code, not like its layout. */
    private fun squashed(text: String): String =
        normalized(text)
            .replace(Regex("\\(\\s+"), "(")
            .replace(Regex("\\s+\\)"), ")")

    private fun section(source: String, anchor: String, end: String? = null): String {
        val start = source.indexOf(anchor)
        assertTrue("anchor not found: $anchor", start >= 0)
        if (end == null) return source.substring(start)
        val to = source.indexOf(end, start + anchor.length)
        assertTrue("$end must follow $anchor", to > start)
        return source.substring(start, to)
    }

    private fun findMainSourceRoot(): File {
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

    private companion object {
        const val REPOSITORY = "com/kennyb1201/kbstream/data/simkl/SimklRepository.kt"
        const val READS = "com/kennyb1201/kbstream/data/simkl/SimklReads.kt"
        const val API = "com/kennyb1201/kbstream/data/simkl/SimklApiService.kt"
        const val MODELS = "com/kennyb1201/kbstream/data/simkl/SimklModels.kt"
        const val HISTORY_WRITES = "com/kennyb1201/kbstream/data/simkl/SimklHistoryWrites.kt"
        const val PLAYBACK_TRACKING = "com/kennyb1201/kbstream/data/simkl/SimklPlaybackTracking.kt"
        const val RATING_WRITES = "com/kennyb1201/kbstream/data/simkl/SimklRatingWrites.kt"
        const val DETAIL_RESUME = "com/kennyb1201/kbstream/ui/detail/DetailPlaybackResume.kt"
        const val DIAGNOSTICS = "com/kennyb1201/kbstream/data/reporting/Diagnostics.kt"
        const val SIMKL_VIEW_MODEL = "com/kennyb1201/kbstream/ui/simkl/SimklViewModel.kt"
    }
}
