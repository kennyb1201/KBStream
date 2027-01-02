package com.kennyb1201.kbstream.ui.components

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Source contract for the versioned, language-partitioned landscape disk layer. */
class LandscapeArtDiskCacheWiringContractTest {

    private val art by lazy { source(ART) }
    private val repository by lazy { source(REPOSITORY) }

    private fun resolve(): String = art
        .substringAfter("internal suspend fun resolveDetailed(")
        .substringBefore("private suspend fun readDiskArt(")

    private fun readDisk(): String = art
        .substringAfter("private suspend fun readDiskArt(")
        .substringBefore("private suspend fun writeDiskArt(")

    private fun writeDisk(): String = art
        .substringAfter("private suspend fun writeDiskArt(")
        .substringBefore("\n}\n\n/**")

    @Test
    fun `the memo answers first, then the disk row, then the lookup`() {
        val resolve = resolve()
        val memo = resolve.indexOf("memo[memoKey]?.let")
        val diskRead = resolve.indexOf("readDiskArt(repository, request, language)")
        val lookup = resolve.indexOf("fetchEnrichedMetaCached(")
        val permit = resolve.indexOf("semaphore.withPermit")
        assertTrue("memo first", memo >= 0)
        assertTrue("disk after memo", diskRead > memo)
        assertTrue("lookup after disk", lookup > diskRead)
        assertTrue("disk before any permit", permit > diskRead)
        assertTrue(resolve.contains("networkGate = { fetch -> gated(fetch) }"))
    }

    @Test
    fun `peek never reads the disk, and stays synchronous`() {
        val peek = art.substringAfter("fun peek(key: String): LandscapeArt?").substringBefore("fun peek(request:")
        assertTrue(peek.contains("memo[landscapeArtMemoKey"))
        assertFalse(peek.contains("readJsonCacheRow") || peek.contains("readDiskArt"))
    }

    @Test
    fun `a disk hit is merged with the current request and language`() {
        val resolve = resolve()
        assertTrue(resolve.contains("readDiskArt(repository, request, language)"))
        assertTrue(resolve.contains("val art = decideLandscapeArt(sources, request)"))
        assertTrue("disk hit reads sources", readDisk().contains("entry.toSources()"))
        assertTrue(
            "disk key carries language and the Top 10 tmdbOnly partition",
            readDisk().contains("landscapeArtDiskKey(request.key, language, request.tmdbOnly)")
        )
    }

    @Test
    fun `complete sources only are stored, never failure pairs`() {
        val resolve = resolve()
        assertTrue(resolve.contains("if (answered) writeDiskArt(repository, request, sources, language)"))
        assertTrue(resolve.contains("answered = answered && fanartAnswered"))
        assertTrue(resolve.contains("fanart?.answered == true"))
        val write = writeDisk()
        assertTrue(write.contains("encodeLandscapeArtDiskEntry(LandscapeArtDiskEntry.ofSources(sources))"))
        assertTrue(write.contains("landscapeArtDiskKey(request.key, language, request.tmdbOnly)"))
        assertFalse("no add-on backdrop in the key", write.contains("addonBackdrop"))
        assertTrue("Top 10 tmdbOnly is a cache partition", write.contains("request.tmdbOnly"))
    }

    @Test
    fun `the disk layer is freshness-checked and best-effort`() {
        assertTrue(readDisk().contains("decodeLandscapeArtDiskEntry(json) ?: return null"))
        assertTrue(readDisk().contains("landscapeArtDiskEntryIsFresh(now - updatedAt, entry)"))
        assertTrue(writeDisk().contains("runCatchingCancellable {"))
        assertTrue(writeDisk().contains("repository.writeJsonCacheRow("))
    }

    @Test
    fun `the row path goes through cacheJson, the budgeted write`() {
        val rowRead = repository.substringAfter("internal suspend fun readJsonCacheRow(")
            .substringBefore("The write half of [readJsonCacheRow]")
        val rowWrite = repository.substringAfter("internal suspend fun writeJsonCacheRow(")
            .substringBefore("Resolves raw Stremio-style ids")
        assertTrue(rowRead.contains("tmdbJsonCacheDao.getByKey(key)"))
        assertTrue(rowWrite.contains("cacheJson(key, json, now)"))
        assertFalse(rowWrite.contains("tmdbJsonCacheDao.upsert"))
    }

    private fun source(path: String): String {
        val file = File(findSourceRoot(), path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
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
        throw AssertionError("main source root not found")
    }

    private companion object {
        const val ART = "com/kennyb1201/kbstream/ui/components/GlobalLandscapeArt.kt"
        const val REPOSITORY = "com/kennyb1201/kbstream/data/tmdb/TmdbRepository.kt"
    }
}
