package com.kennyb1201.kbstream.data.memory

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** F6: trim tiering beyond the guide, and the caches each tier keeps. */
class TrimTierContractTest {

    private fun source(path: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "$prefix" + "src/main/java/" + path)
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $path")
    }

    @Test
    fun `TMDB critical trims large responses and keeps the small identity maps`() {
        val src = source("com/kennyb1201/kbstream/data/tmdb/TmdbRepository.kt")
        val critical = src.substringAfter("ReleaseTier.CRITICAL -> {")
            .substringBefore("ReleaseTier.LOW_MEMORY -> {")
        listOf(
            "detailCache.clear()",
            "railDetailCache.clear()",
            "reviewsCache.clear()",
            "watchProvidersCache.clear()",
            "personCache.clear()"
        ).forEach { assertTrue("critical drops $it", critical.contains(it)) }
        listOf(
            "imdbResolutionMemoryCache.clear()",
            "tmdbResolutionMemoryCache.clear()",
            "externalIdsMemoryCache.clear()",
            "entityLogoMemory.clear()",
            "seasonEpisodesCache.clear()"
        ).forEach { assertFalse("critical keeps $it", critical.contains(it)) }

        val low = src.substringAfter("ReleaseTier.LOW_MEMORY -> {")
            .substringBefore("override fun cacheStats")
        listOf(
            "imdbResolutionMemoryCache.clear()",
            "tmdbResolutionMemoryCache.clear()",
            "externalIdsMemoryCache.clear()",
            "entityLogoMemory.clear()"
        ).forEach { assertTrue("low memory drops $it", low.contains(it)) }
        assertFalse("season cache stays exempt at both tiers", src.contains("seasonEpisodesCache.clear()"))
    }

    @Test
    fun `calendar critical keeps built months and low memory clears them`() {
        val src = source("com/kennyb1201/kbstream/ui/library/LibraryCalendarViewModel.kt")
        val critical = src.substringAfter("ReleaseTier.CRITICAL -> {")
            .substringBefore("ReleaseTier.LOW_MEMORY -> {")
        assertTrue("critical drops details", critical.contains("details.clear()"))
        assertTrue("critical drops progress", critical.contains("progress.clear()"))
        assertFalse("critical keeps monthCache", critical.contains("monthCache.clear()"))
        val low = src.substringAfter("ReleaseTier.LOW_MEMORY -> {")
            .substringBefore("override fun cacheStats")
        assertTrue("low memory drops monthCache", low.contains("monthCache.clear()"))
    }

    @Test
    fun `addon repository is releasable, keeps streams at critical, and try-locks at low`() {
        val src = source("com/kennyb1201/kbstream/data/addon/AddonRepository.kt")
        assertTrue(src.contains("class AddonRepository private constructor() : MemoryPressure.Releasable"))
        assertTrue(src.contains("MemoryPressure.register(this)"))
        assertTrue(src.contains("override fun cacheStats(): String ="))
        assertTrue(src.contains("catalogMutex.tryLock()"))
        assertTrue(src.contains("metaMutex.tryLock()"))
        assertTrue(src.contains("streamsMutex.tryLock()"))
        val release = src.substringAfter("override fun releaseCaches(tier: ReleaseTier) {")
            .substringBefore("private fun clearCatalogCacheUnderLock")
        assertTrue(release.contains("if (tier == ReleaseTier.CRITICAL) return"))
        assertFalse(release.contains("streamsCache.clear()"))
    }
}
