package com.kennyb1201.kbstream.data.simkl

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Serving the Simkl disk blobs while the reads are parked (spec 2026-12-01).
 *
 * The bug: a parked cold start answered nothing - the library and the feed both
 * returned memory-or-nothing without ever consulting the disk blobs a normal
 * cold start serves. The 22:46:54 update install restarted the process mid-park
 * with the morning's blobs on disk the whole time, and the counts resolved from
 * an empty state (Simpsons 0/810, the nulls).
 *
 * The fix is a disk consult, not a network one: zero calls, so the park still
 * cannot spend. These pins check that both paths now share ONE disk helper (so
 * they cannot drift), that the parked answers carry the same token/TTL/owner/
 * epoch checks as the cold start, and that neither branch counts a leg event or
 * touches the API. The behavioural half needs a `Context`, so it is pinned here.
 */
class SimklDiskServeWhileParkedContractTest {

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

    private fun occurrences(haystack: String, needle: String): Int {
        var count = 0
        var index = haystack.indexOf(needle)
        while (index >= 0) {
            count++
            index = haystack.indexOf(needle, index + needle.length)
        }
        return count
    }

    // ── F1: the library blob ─────────────────────────────────────────

    @Test
    fun `the parked library read serves the disk blob instead of nothing`() {
        val repository = repo()
        val function = repository.substringAfter("internal suspend fun getAllShowItemsCached(")
            .substringBefore("private suspend fun libraryBlobFromDiskLocked(")
        val parked = function.substringAfter("if (readsAreParked()) {")
            .substringBefore("// F2 (spec 2026-12-01): the library stops refetching")
        assertTrue(
            "the parked branch must consult the shared fresh-or-last-good helper: " +
                "a park can outlast the blob's 12 h window, and a stale library is " +
                "what the checkmarks are built from (2026-12-03)",
            parked.contains("lastLibraryBlobLocked(")
        )
        assertTrue(
            "and under the library mutex, like every other write of the snapshot",
            parked.contains("allShowItemsMutex.withLock")
        )
        assertTrue(
            "it answers the parsed blob, and null when there is none",
            parked.contains("served.value") && parked.contains("?: return null")
        )
        assertTrue(
            "F1.4: a log line that proves the path ran, with the blob's age",
            parked.contains("\"all-shows served from disk while parked: \"") &&
                parked.contains("age=\${served.ageMs / 60_000L}min")
        )
    }

    @Test
    fun `the parked library read cannot spend or count a leg`() {
        val function = repo().substringAfter("internal suspend fun getAllShowItemsCached(")
            .substringBefore("private suspend fun libraryBlobFromDiskLocked(")
        val parked = function.substringAfter("if (readsAreParked()) {")
            .substringBefore("// F2 (spec 2026-12-01): the library stops refetching")
        assertFalse(
            "a parked read must be incapable of spending: no API call in the branch - $parked",
            parked.contains("api.")
        )
        assertFalse(
            "and no leg-meter tick: a disk serve is not a fetch",
            parked.contains("SimklLegMeter")
        )
    }

    @Test
    fun `the memory fast path still answers without the disk or the mutex`() {
        val function = repo().substringAfter("internal suspend fun getAllShowItemsCached(")
            .substringBefore("private suspend fun libraryBlobFromDiskLocked(")
        val parked = function.substringAfter("if (readsAreParked()) {")
            .substringBefore("allShowItemsMutex.withLock")
        assertTrue(
            "a populated, token-matched snapshot must return before the mutex - the " +
                "hot path stays a field read (F1.3): $parked",
            parked.contains("cachedAllShowItems") &&
                parked.contains("cachedAllShowItemsToken == accessToken") &&
                parked.contains("return it")
        )
    }

    @Test
    fun `the budget-closed library read serves the disk blob too`() {
        // F2's own paragraph promises this branch "serves its 12 h disk blob (the
        // fallback below)" and the code answered memory only. The 16:27 paste
        // shows the cost: `spent=416/600 (reads stop 480)` - past 0.75 x 480 =
        // 360 - beside `simkl=no-answer ... | local=0 keys=0`, after the 16:26
        // install restarted the process and emptied memory.
        val function = repo().substringAfter("internal suspend fun getAllShowItemsCached(")
            .substringBefore("private suspend fun libraryBlobFromDiskLocked(")
        val budgetClosed = function
            .substringAfter("if (!SimklDailyBudget.allows(SimklBudgetLeg.LIBRARY)) {")
            .substringBefore("val now =")
        assertTrue(
            "the closed library must answer its disk blob, as F2 says it does: " +
                "memory alone goes bare after any restart past the line - and the " +
                "fresh-or-last-good helper keeps it answering past the 12 h window",
            budgetClosed.contains("lastLibraryBlobLocked(")
        )
        assertTrue(
            "memory stays first and token-checked, so the common case is a field read",
            budgetClosed.contains("cachedAllShowItemsToken == accessToken")
        )
        assertFalse(
            "and the branch still cannot spend or count a leg - it is a disk read",
            budgetClosed.contains("api.") || budgetClosed.contains("SimklLegMeter")
        )
    }

    @Test
    fun `the library disk consult is one helper used by every path`() {
        val repository = repo()
        // The helper itself is the only thing that serves: one definition, its
        // own fresh-then-stale pair, and the cold start's fresh-only consult.
        assertEquals(
            "the raw helper is called from exactly two places - its own " +
                "fresh-then-stale wrapper and the cold start - so the paths cannot " +
                "drift (F1.1)",
            4,
            occurrences(repository, "libraryBlobFromDiskLocked(")
        )
        val unparked = repository.substringAfter("// Disk fallback so a cold start doesn't re-download")
            .substringBefore("// F0 (spec 2026-11-30): the shared library blob's own fetch")
        assertTrue(
            "the unparked cold start calls the raw helper (fresh only: its fetch is " +
                "right below, so a stale blob must not stand in for it)",
            unparked.contains("libraryBlobFromDiskLocked(")
        )
    }

    @Test
    fun `the library helper keeps the cold-start checks and the mint-time stamp`() {
        val helper = repo().substringAfter("private suspend fun libraryBlobFromDiskLocked(")
            .substringBefore("private suspend fun continueWatchingFromDisk(")
        assertTrue(
            "the account-scoped key the reads use",
            helper.contains("tokenScopedDiskKey(") && helper.contains("ALL_SHOW_ITEMS_DISK_KEY_BASE")
        )
        assertTrue(
            "the same 12 h disk TTL",
            helper.contains("ALL_SHOW_ITEMS_DISK_TTL_MS")
        )
        assertTrue(
            "the blob's OWN mint time, not the read's (Data M4): both stamps",
            occurrences(helper, "diskCached.updatedAt") >= 2
        )
        assertTrue(
            "and the token stamp, so another account's blob can never answer",
            helper.contains("cachedAllShowItemsToken =\n            accessToken")
        )
    }

    // ── F2: the CW feed blob ─────────────────────────────────────────

    @Test
    fun `the parked CW read serves the disk blob when memory is empty`() {
        val repository = repo()
        val fetch = repository.substringAfter("suspend fun getContinueWatching(")
            .substringBefore("private suspend fun completedShowTallies(")
        val parked = fetch.substringAfter("if (!forceRefresh && readsAreParked()) {")
            .substringBefore("// F2 (spec 2026-12-01): the CW core")
        assertTrue(
            "the parked branch must consult the shared feed helper",
            parked.contains("continueWatchingFromDisk(")
        )
        assertTrue(
            "and answer an empty list to legacy callers, or throw for the CW leg " +
                "that must preserve its slot",
            parked.contains("return emptyList()") &&
                parked.contains("throwWhenParkedWithoutAnswer") &&
                parked.contains("throw IllegalStateException(")
        )
        assertTrue(
            "F2.3: a log line with the blob's age",
            parked.contains("\"continue-watching served from disk while parked: \"")
        )
        assertFalse(
            "no CW_FETCH tick: a disk serve is not a fetch",
            parked.contains("SimklLegMeter")
        )
    }

    @Test
    fun `the CW disk consult is one helper used by both paths`() {
        val repository = repo()
        assertEquals(
            "one definition and two call sites (parked + cold start)",
            3,
            occurrences(repository, "continueWatchingFromDisk(")
        )
        val unparked = repository.substringAfter("// Disk fallback so the rail renders immediately")
            .substringBefore("// F0 (spec 2026-11-30): one fetch, counted HERE")
        assertTrue(
            "the unparked cold start calls the same helper",
            unparked.contains("continueWatchingFromDisk(")
        )
    }

    @Test
    fun `the feed helper keeps the owner and epoch checks`() {
        val helper = repo().substringAfter("private suspend fun continueWatchingFromDisk(")
            .substringBefore("private suspend fun readSimklJsonFromDisk(")
        assertTrue(
            "F2.2: the owner + epoch check is load-bearing - a cleared blob must stay refused",
            helper.contains("SimklCacheKeys.mayPublishContinueWatchingFetch(") &&
                helper.contains("currentEpoch = continueWatchingEpoch")
        )
        assertTrue(
            "the same 6 h disk TTL",
            helper.contains("CONTINUE_WATCHING_DISK_TTL_MS")
        )
        assertTrue(
            "memory is populated so the next read is free",
            helper.contains("cachedContinueWatching =") &&
                helper.contains("cachedContinueWatchingOwner =")
        )
    }

    // ── F3: the preload ──────────────────────────────────────────────

    @Test
    fun `the cached-only preload falls back to the blob while parked`() {
        val cachedOnly = repo().substringAfter("suspend fun getWatchedEpisodesForShowByImdbCachedOnly(")
            .substringBefore("private fun watchedEpisodesFromAllShows(")
        assertTrue(
            "F3.1: memory null + parked -> one getAllShowItemsCached, then memory",
            cachedOnly.contains("if (body == null && readsAreParked()) {") &&
                cachedOnly.contains("body = getAllShowItemsCached(")
        )
        assertTrue(
            "and the unparked path still returns null: the F5g contract is parked-only",
            cachedOnly.contains("if (body == null) return null")
        )
    }

    // ── Deliberately unchanged ───────────────────────────────────────

    @Test
    fun `a watched write demotes the blob, and the hard invalidation still deletes`() {
        // Rewritten 2026-12-03. This used to pin the DELETE, on the correctness
        // half: a pre-write blob must never answer a read after the write. The
        // 16:39 paste showed the price of deleting instead of demoting - one
        // finished episode plus a spent read budget left `counts=0 lib=0 mov=0`
        // and `watched: simkl=no-answer` on every Simkl surface until midnight.
        // The correctness half moved into the read path
        // (`blobPostdatesWatchedWrite`), and it is still pinned there.
        val repository = repo()
        // The function ENDS at the watchlist helper's comment: slicing to the
        // next function by name would swallow two unrelated helpers that do
        // delete their own blobs.
        val write = repository.substringAfter("internal suspend fun invalidateWatchedSnapshots()")
            .substringBefore("Drops the plan-to-watch snapshot")
        assertTrue(
            "the write clears memory and KEEPS the disk copy for the reads that " +
                "cannot fetch",
            write.contains("demoteShowLibraryCache()") &&
                !write.contains("deleteByKeys(") &&
                !write.contains("invalidateShowLibraryCache()")
        )
        val demote = repository.substringAfter("private fun demoteShowLibraryCache()")
            .substringBefore("internal suspend fun clearContinueWatchingCache()")
        assertTrue(
            "and demoting is the memory half only",
            demote.contains("cachedAllShowItems = null") &&
                !demote.contains("deleteByKeys(")
        )
        val hard = repository.substringAfter("internal suspend fun invalidateShowLibraryCache()")
            .substringBefore("private fun demoteShowLibraryCache()")
        assertTrue(
            "the HARD invalidation still deletes, for a caller that must leave no copy",
            hard.contains("demoteShowLibraryCache()") &&
                hard.contains("deleteByKeys(") &&
                hard.contains("simklDiskKeys(")
        )
    }

    @Test
    fun `a pre-write blob is refused only where a fetch is still possible`() {
        val repository = repo()
        assertTrue(
            "the fresh memory answer is guarded",
            repository.contains(
                "blobPostdatesWatchedWrite(cachedAllShowItemsBlobUpdatedAt)"
            )
        )
        assertTrue(
            "the fresh DISK answer is guarded too - the age is all the helper " +
                "hands back, so the mint time is derived from it",
            repository.contains("if (blobPostdatesWatchedWrite(now - served.ageMs)) {")
        )
        assertTrue(
            "and the movies pair gets the same guard, on memory and on disk",
            repository.contains("blobPostdatesWatchedWrite(cachedCompletedMovieKeysFetchedAt)") &&
                repository.contains("notBeforeMs = lastWatchedWriteAt()")
        )
        assertTrue(
            "the budget-refused movie read passes NO floor: it cannot fetch, so a " +
                "pre-write pair beats no pair",
            repository.contains(
                "?: completedMovieKeysFromDiskLocked(\n" +
                    "                            accessToken = accessToken,\n" +
                    "                            now = now,\n" +
                    "                            allowExpired = true\n" +
                    "                        )"
            )
        )
    }

    @Test
    fun `the disk TTLs are unchanged`() {
        val repository = repo()
        assertTrue(
            repository.contains("private const val ALL_SHOW_ITEMS_TTL_MS =\n            15L * 60L * 1000L")
        )
        assertTrue(
            repository.contains("private const val ALL_SHOW_ITEMS_DISK_TTL_MS =\n            12L * 60L * 60L * 1000L")
        )
        assertTrue(
            repository.contains("private const val CONTINUE_WATCHING_DISK_TTL_MS =\n            6L * 60L * 60L * 1000L")
        )
    }

    @Test
    fun `the counts screen still hides while parked`() {
        assertTrue(
            "the counts read keeps its null-while-parked answer - this spec does not " +
                "change it",
            source("data/simkl/SimklReads.kt").contains("if (readsAreParked()) return null")
        )
    }
}
