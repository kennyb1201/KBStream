package com.kennyb1201.kbstream.ui.iptv

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The guide entry must not rebuild what a previous entry already built
 * (spec 2026-12-09, F1).
 *
 * The 11:34 paste read `guide.entry first-row=10045ms` with
 * `stages[snapshot=2982ms ... resolve=13ms query=2447ms]` - and `resolve=13ms`
 * is the tell: the match table had already answered every channel, so the
 * 18k-channel snapshot was built for an answer that was in hand, and the window
 * was re-read on an entry whose rows the process had read before. This pins the
 * two repairs at the source, because the repository is an Android class this
 * module cannot instantiate:
 *
 *  - a window read is memoized by the repository (which outlives the screen's
 *    ViewModel), so a second entry answers without the query;
 *  - the snapshot is built only for a channel the match table has NOT answered.
 */
class GuideGridWindowCacheTest {

    private companion object {
        const val REPOSITORY = "com/kennyb1201/kbstream/data/iptv/IptvRepository.kt"
    }

    private fun source(path: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, prefix + "src/main/java/" + path)
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError(
            "main source root not found walking up from " + System.getProperty("user.dir")
        )
    }

    private val repository = source(REPOSITORY)

    private val gridRead: String = repository
        .substringAfter("suspend fun loadGuideGridWindow(")
        .substringBefore("private fun warmMissReason(")

    @Test
    fun `a window the process already read answers before the snapshot or the query`() {
        assertTrue(
            "the answer is memoized",
            repository.contains("private val guideGridWindowCache = ") &&
                repository.contains("MAX_CACHED_GUIDE_GRID_WINDOWS")
        )
        assertTrue(
            "the memo check precedes the match table and the snapshot, so a hit " +
                "costs neither",
            gridRead.indexOf("guideGridWindowCache[windowKey]?.let") in
                1 until gridRead.indexOf("loadCachedMatchesAcrossSources(") &&
                !gridRead.contains("getOrCreateGuideSnapshot(")
        )
        assertTrue(
            "an import invalidates it: its rows were read before the import landed",
            repository.substringAfter("private suspend fun invalidateGuideSnapshot(")
                .substringBefore("private suspend fun loadCachedMatches(")
                .contains("guideGridWindowCache.clear()")
        )
        assertTrue(
            "and memory pressure releases it with the rest of the guide state",
            repository.substringAfter("override fun releaseCaches() {")
                .substringBefore("override fun cacheStats(")
                .contains("guideGridWindowCache.clear()")
        )
    }

    @Test
    fun `the snapshot is built only for a channel the match table has not answered`() {
        assertTrue(
            "the table's verdicts decide what still needs the snapshot",
            gridRead.contains("val unresolved = playlist.channels.filterNot { channel ->") &&
                gridRead.contains("usableCached.containsKey(channel.id)") &&
                gridRead.contains("cachedNegative.containsKey(channel.id)")
        )
        assertTrue(
            "and with nothing unresolved the read is skipped, not built and ignored - and " +
                "the cache-only head skips it too (spec 2026-12-10, F2)",
            gridRead.contains("val snapshots: List<GuideSnapshot> = if (unresolved.isEmpty() || skipResolve) {") &&
                gridRead.contains("\"snapshot=skipped\"")
        )
        assertTrue(
            "a cached match from a source that is no longer configured is not a verdict",
            gridRead.contains("val usableCached = cachedMatches.filterValues { match ->") &&
                gridRead.contains("match.epgUrl.trim().lowercase(Locale.US) in cachedGuideUrlKeys")
        )
        assertTrue(
            "Batch C: program keys are grouped by their matched source and read lite in parallel",
            gridRead.contains("val keysBySource = LinkedHashMap<String, MutableList<String>>()") &&
                gridRead.contains("getProgramsForChannelsInWindowLite(") &&
                gridRead.contains("keysBySource.flatMap { (sourceUrl, programKeys) ->")
        )
        assertTrue(
            "Batch C: per-source match-table loads run in parallel too",
            gridRead.contains("loadCachedMatchesAcrossSources(")
        )
    }
}
