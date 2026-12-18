package com.kennyb1201.kbstream.data.tmdb

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Source contract for Batch A (spec 2026-12-18, Detail tags restore):
 * full callers bypass projections, a rail disk row never enters detailCache,
 * and no cache writer puts RAIL/HERO into the full cache.
 */
class DetailCacheProvenanceContractTest {

    private val repository: String = source("TmdbRepository.kt")

    private fun source(name: String): String {
        val roots = listOf(
            "src/main/java/com/kennyb1201/kbstream/data/tmdb",
            "app/src/main/java/com/kennyb1201/kbstream/data/tmdb"
        )
        val file = roots.map { File(it, name) }.firstOrNull { it.isFile }
            ?: error("source missing: $name")
        return file.readText()
    }

    @Test
    fun `enriched full callers bypass non-full memory entries`() {
        assertTrue(repository.contains("cachedDetailUsableFor(full, cached.completeness, parked)"))
        assertTrue(repository.contains("cachedDetailUsableFor(full = true, completeness = cached.completeness, parked = parked)"))
    }

    @Test
    fun `rail disk rows file only into the rail cache and keep the rail tag`() {
        val external = repository.substringAfter("suspend fun lookupDetailByExternalId(")
            .substringBefore("private suspend fun fetchDetailByExternalId(")
        assertTrue(external.contains("railDetailCache[key] = CachedDetail(now, parsed, DetailCompleteness.RAIL)"))
        val railDiskBlock = external.substringAfter("if (railDiskCached != null")
            .substringBefore("F5h (spec 2026-11-27)", missingDelimiterValue = external)
        assertFalse(
            "the rail disk row must never be promoted into the full detail cache",
            railDiskBlock.contains("detailCache[key] =")
        )
        assertTrue(external.contains("TmdbDetailLookup.Found(parsed, DetailCompleteness.RAIL)"))
    }

    @Test
    fun `no writer tags detailCache with rail or hero`() {
        val writers = Regex("detailCache\\[[^\\]]+\\]\\s*=\\s*[^\\n]+").findAll(repository)
            .map { it.value }
            .toList()
        assertTrue(writers.isNotEmpty())
        writers.forEach { writer ->
            assertTrue(
                "full cache writer must write a FULL tag: $writer",
                writer.contains("DetailCompleteness.FULL") ||
                    writer.contains("cached.completeness") ||
                    writer.contains("entry.completeness") ||
                    writer.contains("CachedDetail(now, parsed, DetailCompleteness.FULL)") ||
                    writer.contains("CachedDetail(now, detail, DetailCompleteness.FULL)") ||
                    writer.contains("CachedDetail(now, result, DetailCompleteness.FULL)") ||
                    writer.contains("CachedDetail(now, cached.second, cached.completeness)")
            )
        }
        assertFalse(repository.contains("detailCache[key] = now to"))
    }

    @Test
    fun `disk full parse files a projection into the rail cache`() {
        assertTrue(repository.contains("parsed.railProjection(),\n                    DetailCompleteness.RAIL"))
    }

    @Test
    fun `parked full answers carry the projection tag instead of pretending to be full`() {
        assertTrue(repository.contains("if (full && parked) {"))
        assertTrue(repository.contains("onCompleteness?.invoke(fallback.second)"))
        assertTrue(repository.contains("cachedDetailUsableFor(full = true, completeness = cached.completeness, parked = parked)"))
    }

    @Test
    fun `cachedDetailByTmdbId never returns a projection`() {
        val body = repository.substringAfter("suspend fun cachedDetailByTmdbId(")
            .substringBefore("suspend fun getByCompany(")
        assertTrue(body.contains("cached.completeness == DetailCompleteness.FULL"))
    }
}
