package com.kennyb1201.kbstream.data.simkl

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The movies pair's park gate, pinned at the source (spec 2026-12-01).
 *
 * The storm was 32 pair refreshes / 64 calls in one process, every one a 429,
 * because the pair was the one Simkl read with no park gate - and because no
 * fetch ever succeeded, neither the 15-minute TTL nor the 12-hour disk copy ever
 * engaged to stop it. `SimklMoviesPairGateTest` pins the failed-at window's
 * arithmetic; this file pins the order the repository now checks things in, the
 * park the pair finally establishes, and the single preload the Home pass runs.
 *
 * A gate that is deleted or moved below the call is invisible on a normal day:
 * the badges stay right while the pair keeps spending. These pins catch that.
 */
class SimklMoviesPairGateContractTest {

    private fun source(path: String): String =
        File(findMainSourceRoot(), "com/kennyb1201/kbstream/$path").readText()

    /**
     * The main source root, walked up to from the test's working directory: the
     * Gradle test task runs with the MODULE directory as `user.dir`, a bare
     * JUnit run at the repo root. Same walker as `SimklRequestVolumeContractTest`.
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

    private fun repo() = source("data/simkl/SimklRepository.kt")

    /** The pair's own function, up to the park field's doc. */
    private fun pair(): String =
        repo().substringAfter("internal suspend fun getCompletedMovieKeysOrNull(")
            .substringBefore("When the read legs may ask Simkl again")

    /** How many times [needle] appears in [haystack]. */
    private fun occurrences(haystack: String, needle: String): Int {
        var count = 0
        var index = haystack.indexOf(needle)
        while (index >= 0) {
            count++
            index = haystack.indexOf(needle, index + needle.length)
        }
        return count
    }

    // ── F1: the park gate ─────────────────────────────────────────────

    @Test
    fun `the pair checks the park first, before its TTL and before the disk copy`() {
        val pair = pair()
        val gateAt = pair.indexOf("if (readsAreParked()) {")
        val ttlAt = pair.indexOf("COMPLETED_MOVIES_TTL_MS")
        // The disk copy is a call now (2026-12-03): the budget refusal answers
        // it too, so the read - constant, TTL and cache writes - lives in one
        // helper instead of being inlined under the memory check. The ordering
        // this pins is unchanged: no disk consult may run before the park gate.
        val diskAt = pair.indexOf("completedMovieKeysFromDiskLocked(")
        assertTrue("the park gate must exist in the pair", gateAt >= 0)
        assertTrue("the memory TTL must still be checked", ttlAt >= 0)
        assertTrue("the disk copy must still be reachable from the pair", diskAt >= 0)
        assertTrue(
            "the gate must run FIRST - before the memory TTL, the disk copy and the " +
                "network - or a warm TTL would answer while the quota is spent and a " +
                "cold one would pay the pair anyway",
            gateAt < ttlAt && gateAt < diskAt
        )
    }

    @Test
    fun `the gated answer is the previous set, token-matched, or null`() {
        val pair = pair()
        val gateAt = pair.indexOf("if (readsAreParked()) {")
        assertTrue("the park gate must exist before its answer can be checked", gateAt >= 0)
        val gateBlock = pair.substring(gateAt).substringBefore("\n            }")
        assertTrue(
            "the gate returns the previous set for THIS account, never another's - " +
                "the all-shows gate's rule: $gateBlock",
            gateBlock.contains("cached") &&
                gateBlock.contains("cachedCompletedMovieKeysToken == accessToken")
        )
        assertTrue(
            "and null when there is none, which is what keeps the counts screen's " +
                "both-legs-or-nothing rule honest",
            pair.contains("return@withLock cached")
        )
    }

    @Test
    fun `the gate is unconditional - forceRefresh does not bypass it`() {
        val gateBlock = pair().substringAfter("if (readsAreParked()) {")
            .substringBefore("}")
        assertFalse(
            "a forced caller is a wish for fresh data, not a licence to ignore a 429 " +
                "(the all-shows gate's reading): $gateBlock",
            gateBlock.contains("forceRefresh")
        )
    }

    @Test
    fun `a gated return never counts a leg event`() {
        val pair = pair()
        val gateAt = pair.indexOf("if (readsAreParked()) {")
        val failedAt = pair.indexOf("SimklMoviesPairGate.isHeldAfterFailure(")
        val meterAt = pair.indexOf("SimklLegMeter.record(\n                SimklLegMeter.MOVIES")
        assertTrue("the meter must still exist", meterAt >= 0)
        assertTrue(
            "both gates return before the meter: the leg line counts network " +
                "fetches, and a parked or held answer is not one",
            gateAt < meterAt && failedAt > 0 && failedAt < meterAt
        )
    }

    // ── F1.4: the pair parks on a refusal ─────────────────────────────

    @Test
    fun `a non-2xx pair parks the read legs for its own Retry-After`() {
        val pair = pair()
        val failedBranch = pair.substringAfter(
            "if (!completedResponse.isSuccessful || !allItemsResponse.isSuccessful) {"
        )
        assertTrue(
            "the pair was a silent 429 consumer: its refusal must park the reads",
            failedBranch.contains("parkReads(")
        )
        assertTrue(
            "with the failing response's own code and header, exactly as the " +
                "all-shows fetch parks",
            failedBranch.contains("code = failedResponse.code()") &&
                failedBranch.contains("retryAfter = failedResponse.headers()[\"Retry-After\"]")
        )
        assertTrue(
            "and the failing half must be the one that failed, not always the first",
            failedBranch.contains("if (!completedResponse.isSuccessful) {")
        )
    }

    // ── F3: the failed-at window ──────────────────────────────────────

    @Test
    fun `the failed-at window sits between the park gate and the TTL`() {
        val pair = pair()
        val gateAt = pair.indexOf("if (readsAreParked()) {")
        val failedAt = pair.indexOf("SimklMoviesPairGate.isHeldAfterFailure(")
        val ttlAt = pair.indexOf("COMPLETED_MOVIES_TTL_MS")
        assertTrue(
            "the stamp must be an in-memory field, not a pref (F3.4): a persisted " +
                "failure would outlive the outage it measured",
            repo().contains("@Volatile\n    private var lastMoviesPairFailedAtMs: Long = 0L")
        )
        assertFalse(
            "no prefs store may carry the failed-at stamp",
            source("data/simkl/SimklBudgetPrefsStore.kt").contains("moviesPairFailed") ||
                source("data/simkl/SimklRatingWrites.kt").contains("moviesPairFailed")
        )
        assertTrue(
            "order: park -> failed-at -> memory TTL",
            gateAt > 0 && failedAt > gateAt && ttlAt > failedAt
        )
    }

    @Test
    fun `a thrown attempt stamps the failure and re-throws it`() {
        val pair = pair()
        assertEquals(
            "both calls (completed + all-items) are wrapped in their own catch",
            2,
            occurrences(pair, "} catch (e: Exception) {")
        )
        pair.split("} catch (e: Exception) {").drop(1).forEach { catchBlock ->
            assertTrue(
                "each catch must stamp the failure before it re-throws: $catchBlock",
                catchBlock.substringBefore("throw e").contains("lastMoviesPairFailedAtMs")
            )
        }
        assertEquals(
            "and both must re-throw: the caller's keepPreviousOnFailure path is unchanged",
            2,
            occurrences(pair, "throw e")
        )
    }

    @Test
    fun `a failure with no snapshot is stamped and a success clears it`() {
        val pair = pair()
        assertTrue(
            "a non-2xx answer with nothing to serve is a failure of the pair, not a " +
                "quiet empty answer",
            pair.contains("if (cached == null) {\n                lastMoviesPairFailedAtMs")
        )
        assertTrue(
            "and the first successful pair clears the window, re-engaging both TTLs",
            pair.contains("lastMoviesPairFailedAtMs =\n                0L")
        )
    }

    // ── Deliberately unchanged ────────────────────────────────────────

    @Test
    fun `the pair's TTL values are unchanged`() {
        val repo = repo()
        assertTrue(
            repo.contains("private const val COMPLETED_MOVIES_TTL_MS =\n            15L * 60L * 1000L")
        )
        assertTrue(
            repo.contains("private const val COMPLETED_MOVIES_DISK_TTL_MS =\n            12L * 60L * 60L * 1000L")
        )
    }

    @Test
    fun `the counts screen and the worker keep their own park gates`() {
        val reads = source("data/simkl/SimklReads.kt")
        assertTrue(
            "counts still park-gates first and answers null",
            reads.contains("if (readsAreParked()) return null")
        )
        val workerProbe = repo().substringAfter("internal suspend fun refreshWatchedActivity")
            .substringBefore("return try {")
        assertTrue(
            "the worker probe still answers attempted = false while parked",
            workerProbe.contains("if (readsAreParked()) {") &&
                workerProbe.contains("attempted =\n                    false")
        )
    }

    // ── F2: one preload per Home pass ─────────────────────────────────

    @Test
    fun `the combined method runs exactly one preload`() {
        val watched = source("data/watched/WatchedStatusRepository.kt")
        val combined = watched.substringAfter("suspend fun preloadAndGetWatchedAndPartialKeys(")
            .substringBefore("private suspend fun partialWatchedKeysFromCache(")
        assertEquals(
            "one preload for both halves - that is the whole point",
            1,
            occurrences(combined, "preload(\n            items\n        )")
        )
        assertTrue(
            "watched first, partial second: the order the two calls had",
            combined.indexOf("watchedKeysFromCache(") < combined.indexOf("partialWatchedKeysFromCache(")
        )
    }

    @Test
    fun `the Home pass calls the combined method and no longer preloads twice`() {
        val home = source("ui/home/HomeViewModel.kt")
        assertTrue(
            "Home must use the single-preload method",
            home.contains("preloadAndGetWatchedAndPartialKeys(")
        )
        assertFalse(
            "and must not call the single-half methods at all - two of those are two preloads",
            home.contains(".preloadAndGetWatchedKeys(") ||
                home.contains(".preloadAndGetPartiallyWatchedKeys(")
        )
    }

    @Test
    fun `the other two-half callers were switched too`() {
        val callers = listOf(
            "data/tmdb/RecommendationBlend.kt",
            "ui/library/LibraryViewModel.kt",
            "ui/search/SearchViewModel.kt"
        )
        callers.forEach { path ->
            val text = source(path)
            assertTrue(
                "$path called both halves sequentially and must use the combined method",
                text.contains("preloadAndGetWatchedAndPartialKeys(")
            )
            assertFalse(
                "$path must not keep a half-call that would run a second preload",
                text.contains(".preloadAndGetWatchedKeys(") ||
                    text.contains(".preloadAndGetPartiallyWatchedKeys(")
            )
        }
    }

    @Test
    fun `the single-half methods remain for callers that ask for one half`() {
        val watched = source("data/watched/WatchedStatusRepository.kt")
        assertTrue(
            watched.contains("suspend fun preloadAndGetWatchedKeys(")
        )
        assertTrue(
            watched.contains("suspend fun preloadAndGetPartiallyWatchedKeys(")
        )
    }
}
