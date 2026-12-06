package com.kennyb1201.kbstream.data.simkl

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The daily budget's wiring, pinned at the source (spec 2026-12-01).
 *
 * `SimklDailyBudgetTest` pins the arithmetic on the object itself. What it
 * cannot pin is where the object is ASKED: the interceptor's place in the
 * client chain (outside the rate limiter, or a refusal would be retried), the
 * gates at the legs whose thresholds are the spec's, and the diagnostics line's
 * place in a paste. None of that needs an Android context, so all of it is a
 * source pin - the same shape `SimklRequestVolumeContractTest` uses.
 *
 * A gate that is deleted is invisible on a normal day: the budget's numbers
 * stay right while the leg it was supposed to stop keeps spending. That is the
 * failure these pins exist to catch.
 */
class SimklDailyBudgetContractTest {

    private fun repo() = File(findMainSourceRoot(), "com/kennyb1201/kbstream")

    private fun source(path: String): String =
        File(repo(), path).readText()

    /**
     * The main source root, walked up to from the test's working directory.
     *
     * The Gradle test task runs with the MODULE directory as `user.dir` (so
     * `<repo>/app`), while a bare JUnit run may start at the repo root - and
     * assuming either one put `app/app/...` on the first and nothing on the
     * second. Same walker as `SimklRequestVolumeContractTest`.
     */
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

    // ── The server's own numbers (2026-12-06) ───────────────────────────

    @Test
    fun `the allowance is read off every response, not guessed`() {
        // Simkl publishes the account's daily allowance and what is left of it
        // on every V2 response. The app guessing 600 against a Free account's
        // 500 is why it could never finish a day inside its own envelope, and
        // why an evening 429 (five hours before the server's own reset) pinned
        // the guess to its floor.
        val interceptor = source("data/simkl/SimklBudgetInterceptor.kt")
        assertTrue(
            "the headers must be read",
            interceptor.contains("\"X-RateLimit-Limit\"") &&
                interceptor.contains("\"X-RateLimit-Remaining\"")
        )
        assertTrue(
            "and handed to the budget with the response",
            interceptor.contains("observeServerQuota(")
        )
        val budget = source("data/simkl/SimklDailyBudget.kt")
        assertTrue(
            "the gate must use the remainder once it is known",
            budget.contains("val remaining = serverRemaining")
        )
        assertTrue(
            "the 429 rule must not shrink an allowance the server stated",
            budget.contains("if (serverLimit > 0)") && budget.contains("envelope = serverLimit")
        )
        assertTrue(
            "and a scored day must not step a server figure up",
            budget.contains("if (serverLimit > 0) return")
        )
    }

    @Test
    fun `the server's figures survive a restart`() {
        // A restart that forgot the remainder would go back to guessing, and a
        // day spent to the last request would look fresh again at launch.
        val store = source("data/simkl/SimklBudgetPrefsStore.kt")
        assertTrue(store.contains("serverLimit = prefs.getInt("))
        assertTrue(store.contains("serverRemaining = prefs.getInt("))
        assertTrue(store.contains("putInt(key(KEY_SERVER_REMAINING, account), record.serverRemaining)"))
    }

    // ── The interceptor's place in the chain ───────────────────────────

    @Test
    fun `the budget interceptor is registered outside the rate limiter`() {
        val client = source("data/simkl/SimklRepository.kt")
        val chain = client.substringAfter("private val okHttpClient by lazy")
            .substringBefore("private val refreshClient")
        val budgetAt = chain.indexOf("addInterceptor(SimklBudgetInterceptor())")
        val limiterAt = chain.indexOf("addInterceptor(SimklRateLimitInterceptor())")
        assertTrue("the budget interceptor must be on the Simkl client", budgetAt >= 0)
        assertTrue("the rate limiter must still be on the Simkl client", limiterAt >= 0)
        assertTrue(
            "the budget must sit OUTSIDE the rate limiter: a refusal that reached it " +
                "would be classified and retried - $chain",
            budgetAt < limiterAt
        )
        assertTrue(
            "and after the query interceptor, so the refusal carries the client id " +
                "path a retry would have used",
            chain.indexOf("addInterceptor(\n                SimklQueryInterceptor(") < budgetAt
        )
    }

    @Test
    fun `the interceptor charges only after proceed and refuses before it`() {
        val interceptor = source("data/simkl/SimklBudgetInterceptor.kt")
        val body = interceptor.substringAfter("override fun intercept")
        val checkAt = body.indexOf("tryAcquire(")
        val proceedAt = body.indexOf("chain.proceed(")
        val chargeAt = body.indexOf("charge(1, leg)")
        assertTrue("a refusal must be decided before the request leaves", checkAt in 0 until proceedAt)
        assertTrue(
            "counting must follow a successful proceed (the MDBList LS-P2-19 rule): a " +
                "request that never reached the server must not burn budget",
            chargeAt > proceedAt
        )
        assertTrue(
            "auth is counted but never refused",
            interceptor.contains("leg != SimklBudgetLeg.AUTH")
        )
        assertTrue(
            "the refusal is the synthetic 429, not a fabricated network answer",
            interceptor.contains("SIMKL_LOCAL_BUDGET_CODE") &&
                interceptor.contains("SIMKL_LOCAL_BUDGET_MESSAGE")
        )
    }

    // ── The leg gates ─────────────────────────────────────────────────

    @Test
    fun `the movies pair is gated before it spends`() {
        val repo = source("data/simkl/SimklRepository.kt")
        val gateAt = repo.indexOf("SimklDailyBudget.allows(SimklBudgetLeg.MOVIES)")
        val meterAt = repo.indexOf("SimklLegMeter.record(\n                SimklLegMeter.MOVIES")
        assertTrue("the pair's budget gate must exist", gateAt >= 0)
        assertTrue(
            "the gate must run before the pair's requests are counted and sent",
            gateAt < meterAt
        )
    }

    @Test
    fun `the library blob stops refetching at its threshold`() {
        val repo = source("data/simkl/SimklRepository.kt")
        val blob = repo.substringAfter("internal suspend fun getAllShowItemsCached")
            .substringBefore("private suspend fun")
        assertTrue(
            "the library walk's budget gate must exist",
            blob.contains("SimklDailyBudget.allows(SimklBudgetLeg.LIBRARY)")
        )
        assertTrue(
            "and answer the snapshot only for the account it was minted for",
            blob.contains("cachedAllShowItems") &&
                blob.contains("cachedAllShowItemsToken == accessToken")
        )
        // The branch used to answer memory ONLY, so any process that started
        // after the 75% line (an update install, a kill) had nothing and said
        // no-answer for every show until midnight - the 16:27 paste. The disk
        // blob is what F2's own paragraph promised it; a disk read spends zero
        // calls.
        assertTrue(
            "and the disk blob behind it, which memory-only did not have",
            blob.contains("libraryBlobFromDiskLocked(")
        )
        assertTrue(
            "forceRefresh must not bypass it - it is a wish for fresh data, not a licence",
            blob.contains("`forceRefresh` does not bypass this either")
        )
    }

    @Test
    fun `the CW tallies walk is gated but the CW core runs to the read budget`() {
        val repo = source("data/simkl/SimklRepository.kt")
        val talliesGate = repo.indexOf("SimklDailyBudget.allows(SimklBudgetLeg.CW_TALLIES)")
        val walkAt = repo.indexOf("val walked =\n            buildList {")
        assertTrue("the 85% tallies gate must exist", talliesGate >= 0)
        assertTrue("and run before the walk", talliesGate < walkAt)

        val feed = repo.substringAfter("suspend fun getContinueWatching(")
            .substringBefore("private suspend fun completedShowTallies")
        assertTrue(
            "the CW core has a gate of its own, answering the cached feed - for " +
                "THIS account: since 2026-12-04 the feed outlives a profile switch, " +
                "so the refusal is token-guarded too",
            feed.contains("SimklDailyBudget.allows(SimklBudgetLeg.CW_CORE)") &&
                feed.contains("return cachedContinueWatching") &&
                feed.contains("cachedContinueWatchingToken == accessToken")
        )
        assertFalse(
            "the core gate must not be park-shaped: nothing in the feed may write " +
                "readsParkedUntilMs - a budget refusal is not a 429",
            feed.contains("readsParkedUntilMs =")
        )
    }

    @Test
    fun `counts and detail playback answer their fallback instead of spending past it`() {
        val reads = source("data/simkl/SimklReads.kt")
        assertTrue(
            "the counts read must answer its caches at its threshold, not park",
            reads.contains("val countsAllowed = SimklDailyBudget.allows(SimklBudgetLeg.COUNTS)") &&
                !reads.contains("if (!SimklDailyBudget.allows(SimklBudgetLeg.COUNTS)) return null") &&
                !reads.contains("readsParkedUntilMs")
        )
        assertTrue(
            "and a cache answer is not metered as a fetch",
            reads.contains("if (countsAllowed) {") &&
                reads.indexOf("if (countsAllowed) {") <
                reads.indexOf("SimklLegMeter.record(")
        )
        val detail = source("ui/detail/DetailPlaybackResume.kt")
        assertTrue(
            "Detail's resume lookup must answer its memo at its threshold",
            detail.contains("SimklBudgetLeg.DETAIL_PLAYBACK")
        )
    }

    @Test
    fun `writes are gated - completions queue, ratings pause, scrobbles skip`() {
        val history = source("data/simkl/SimklHistoryWrites.kt")
        assertEquals(
            "every history write impl - four pushes and two removals - must check the " +
                "ceiling before spending",
            6,
            Regex("SimklDailyBudget\\.allows\\(SimklBudgetLeg\\.COMPLETIONS\\)")
                .findAll(history)
                .count()
        )
        val ratings = source("data/simkl/SimklRatingWrites.kt")
        assertTrue(
            "a rating past the ceiling keeps the caller's queue (PAUSED), never a drop",
            ratings.contains("SimklDailyBudget.allows(SimklBudgetLeg.RATINGS)") &&
                ratings.contains("return SimklRatingOutcome.PAUSED")
        )
        val scrobble = source("data/simkl/SimklPlaybackTracking.kt")
        assertTrue(
            "a scrobble past the ceiling is skipped as while parked",
            scrobble.contains("SimklDailyBudget.allows(SimklBudgetLeg.SCROBBLE)")
        )
    }

    // ── A refusal is not a 429 ────────────────────────────────────────

    @Test
    fun `a budget refusal never parks the read legs`() {
        val repo = source("data/simkl/SimklRepository.kt")
        val park = repo.substringAfter("internal fun parkReads(")
            .substringBefore("suspend fun getContinueWatching(")
        assertTrue(
            "parkReads must match the local refusal before doing any arithmetic",
            park.contains("if (bodyError == SIMKL_LOCAL_BUDGET_ERROR) return")
        )
        assertTrue(
            "and the refusal's body error must be distinct from every server class",
            source("data/simkl/SimklBudgetBlock.kt").contains("budget_exceeded")
        )
    }

    @Test
    fun `the park that stops the reads also teaches the envelope`() {
        // Field report 2026-12-02: the paste showed `parked 37min (429
        // USER_DAILY)` beside `learned=600`. The park is decided in the
        // repository from a classification of its own, and the budget's learning
        // lived only in the OkHttp interceptor - so the 429 that actually parked
        // the account taught it nothing.
        val repo = source("data/simkl/SimklRepository.kt")
        val park = repo.substringAfter("internal fun parkReads(")
            .substringBefore("suspend fun getContinueWatching(")

        assertTrue(
            "parkReads must tell the budget what refused it",
            park.contains("SimklDailyBudget.noteRateLimit(") &&
                park.contains("kind = quota,")
        )
        assertTrue(
            "and it must classify before it teaches",
            park.indexOf("val quota =") < park.indexOf("SimklDailyBudget.noteRateLimit(")
        )
        assertTrue(
            "a locally refused budget must not teach it anything",
            park.indexOf("SIMKL_LOCAL_BUDGET_ERROR) return") <
                park.indexOf("SimklDailyBudget.noteRateLimit(")
        )
    }

    @Test
    fun `the learning rule runs where the 429 class is read`() {
        val interceptor = source("data/simkl/SimklAuthInterceptors.kt")
        val rateLimit = interceptor.substringAfter("class SimklRateLimitInterceptor")
            .substringBefore("private companion object")
        assertTrue(
            "a 429's class must reach the envelope before the answer is returned",
            rateLimit.contains("SimklDailyBudget.noteRateLimit(") &&
                rateLimit.contains("retryAfterSeconds = response.header(\"Retry-After\")?.toLongOrNull()")
        )
        assertTrue(
            "the learning must happen before the daily-class early return",
            rateLimit.indexOf("noteRateLimit(") < rateLimit.indexOf("isDailyQuota(limit)")
        )
    }

    // ── The day's other ends ──────────────────────────────────────────

    @Test
    fun `the budget is installed at app start and the count survives a restart`() {
        assertTrue(
            "app start must install the persisted store before any leg can spend",
            source("MainApplication.kt").contains("installSimklDailyBudget(this)")
        )
        assertTrue(
            "the store's own prefs file, not the park's",
            source("data/simkl/SimklBudgetPrefsStore.kt")
                .contains("kbstream_simkl_daily_budget")
        )
    }

    @Test
    fun `the spend line is printed beside the leg line`() {
        val diagnostics = source("data/reporting/Diagnostics.kt")
        val legsAt = diagnostics.indexOf("SimklLegMeter.line()")
        val spendAt = diagnostics.indexOf("SimklDailyBudget.line(")
        assertTrue("the spend line must be in a paste", spendAt >= 0)
        assertTrue(
            "immediately after the leg line, so the two are read together",
            legsAt >= 0 && spendAt > legsAt && spendAt - legsAt < 1_200
        )
    }

    @Test
    fun `spend rides the profiles blob with MAX semantics`() {
        val manager = source("data/sync/ProfileManager.kt")
        assertTrue(
            "publish the active profile's spend into the blob it already pushes",
            manager.contains("SimklDailyBudget.sharedSpendForPublish()") &&
                manager.contains("put(\"simklSpendDay\", share.day)") &&
                manager.contains("put(\"simklSpend\", share.spent)") &&
                manager.contains("put(\"simklSpendAccount\", share.accountHash)")
        )
        assertTrue(
            "apply a pulled figure through the budget's MAX rule, tagged by account",
            manager.contains("SimklDailyBudget.applySharedSpend(day, count, accountHash)")
        )
        assertFalse(
            "no new sync channel: no second key written for Simkl spend",
            manager.contains("SimklDailyBudget.publishSpend(")
        )
    }

    @Test
    fun `the completion queue holds for the budget instead of walking the backoff`() {
        val rules = source("data/simkl/SimklCompletionQueueRules.kt")
        assertTrue(
            "a budget hold is a due-time, never an attempt",
            rules.contains("fun heldForBudget(") &&
                rules.contains("attempts unchanged")
        )
        assertTrue(
            "the due time respects the hold",
            rules.contains("maxOf(retryAt, entry.holdUntil)")
        )
        val drain = source("data/simkl/SimklCompletionSubmission.kt")
        assertTrue(
            "the drain checks the budget before sending anything and holds the queue",
            drain.contains("SimklDailyBudget.allows(SimklBudgetLeg.COMPLETIONS)") &&
                drain.contains("SimklCompletionQueue.holdForBudget(app, it, resetAt)")
        )
    }

}
