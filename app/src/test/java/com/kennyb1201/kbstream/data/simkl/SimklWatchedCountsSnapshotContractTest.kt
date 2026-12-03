package com.kennyb1201.kbstream.data.simkl

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The connect page's totals survive a leg that cannot answer (F6, 2026-12-03).
 *
 * Three field reports have asked why the page shows nothing. The 16:39 paste
 * on 0.9.641 answers it: `counts=0 lib=0 mov=0` with `library spent=180/160
 * BLOCKED`, i.e. neither of the counters' two legs could be read and neither had
 * a copy - the library blob had just been deleted by a finished episode and the
 * refetch was refused. Fixing the delete leaves one case it cannot cover: a
 * process whose caches were never populated on a day that has nothing left to
 * spend. The totals themselves are two ints, so they get their own row.
 *
 * Pins, not behaviour: `getWatchedCountsImpl` needs an authenticated repository
 * with a Context, so what is checked here is the shipped source's shape.
 */
class SimklWatchedCountsSnapshotContractTest {

    private val reads by lazy { source(READS) }
    private val repository by lazy { source(REPOSITORY) }

    /** The counts read, from its signature to the account read that follows it. */
    private val counts by lazy {
        reads.slice(
            "suspend fun SimklRepository.getWatchedCountsImpl(",
            "suspend fun SimklRepository.getAccountInfoImpl("
        )
    }

    @Test
    fun `a both-legs answer is written down before it is returned`() {
        val answered = counts.indexOf("val counts =\n        SimklWatchedCounts(")
        val saved = counts.indexOf("saveWatchedCountsSnapshot(")
        val returned = counts.indexOf("return counts")
        assertTrue("the counts are still built once", answered >= 0)
        assertTrue("the snapshot is saved at that point", saved > answered)
        assertTrue("and before the answer leaves, so a kill cannot lose it", returned > saved)
    }

    @Test
    fun `a missing leg answers the stored totals, not nothing`() {
        assertTrue(
            "the both-legs-or-nothing rule still decides that something is missing",
            counts.contains("if (shows == null || movies == null) {")
        )
        assertTrue(
            "but its answer is now the account's own last totals - the page's only " +
                "source a spent day cannot refuse",
            counts.contains("return watchedCountsSnapshot(accessToken)") &&
                !counts.contains("if (shows == null || movies == null) return null")
        )
        assertTrue(
            "and it is not a substitute for HALF an answer: both numbers come from " +
                "the snapshot together, never one fresh and one stored",
            counts.indexOf("return watchedCountsSnapshot(accessToken)") <
                counts.indexOf("saveWatchedCountsSnapshot(")
        )
    }

    @Test
    fun `the row is account-stamped, bounded, and dropped on disconnect`() {
        assertTrue(
            "the snapshot is keyed by the same account stamp the blobs use, so a " +
                "re-link as someone else cannot inherit the totals",
            repository.contains("internal suspend fun watchedCountsSnapshot(") &&
                repository.contains("tokenScopedDiskKey(\n                    WATCHED_COUNTS_DISK_KEY_BASE,")
        )
        assertTrue(
            "the write is the same key, and it stamps its own instant",
            repository.contains("internal suspend fun saveWatchedCountsSnapshot(") &&
                repository.contains("WATCHED_COUNTS_DISK_KEY_BASE,\n                            accessToken")
        )
        assertTrue(
            "a month: the figure is a library TOTAL that moves by one per watch, " +
                "so age only stops a long-dead account's totals answering",
            repository.contains("private const val WATCHED_COUNTS_DISK_TTL_MS =\n            30L * 24L * 60L * 60L * 1000L") &&
                repository.contains("row.updatedAt >= WATCHED_COUNTS_DISK_TTL_MS")
        )
        assertTrue(
            "and DISCONNECT drops it with the other account-scoped blobs",
            repository.contains(
                "// The stored totals belong to the account that is leaving\n" +
                    "                // (F6): a reconnect as someone else must not inherit them.\n" +
                    "                WATCHED_COUNTS_DISK_KEY_BASE,"
            )
        )
        assertTrue(
            "a malformed row is no answer at all (two ints or nothing)",
            repository.contains("if (pair == null || pair.size != 2) return null")
        )
    }

    private fun source(relative: String): String {
        val file = File(findSourceRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun String.slice(startMarker: String, endMarker: String): String {
        val start = indexOf(startMarker)
        assertTrue("$startMarker is missing", start >= 0)
        val end = indexOf(endMarker, start)
        assertTrue("$endMarker is missing after $startMarker", end > start)
        return substring(start, end)
    }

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

    private companion object {
        const val READS = "com/kennyb1201/kbstream/data/simkl/SimklReads.kt"
        const val REPOSITORY = "com/kennyb1201/kbstream/data/simkl/SimklRepository.kt"
    }
}
