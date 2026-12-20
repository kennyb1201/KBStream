package com.kennyb1201.kbstream.data.tmdb

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The poisoned-row repair (spec 2026-11-30, F1).
 *
 * South Park's detail row was cached from TMDB data whose US certification said
 * `TV-Y`. Clearing the cache would re-fetch the working set, and `forceRefresh`
 * cannot help while TMDB is parked (a parked bucket answers from its caches
 * however old they are), so the repair drops the one (id, type) row - memory and
 * both disk shapes - once per install, from the startup scope.
 *
 * The invalidation itself needs Room and a Context, so the behaviour is pinned
 * on the sources; the cache keys it must hit and the "once" guard are the whole
 * contract.
 */
class TmdbCacheRepairContractTest {

    @Test
    fun `the invalidation drops both cache shapes and does not wipe the cache`() {
        val repo = source(REPO)
        val fn = repo.substringAfter("suspend fun invalidateDetail(")
            .substringBefore("private val seasonEpisodesCache")
        assertTrue(
            "the full detail row must leave memory",
            fn.contains("detailCache.remove(key)")
        )
        assertTrue(
            "and the rail/resume projection is a second answer the next read could land on",
            fn.contains("railDetailCache.remove(key)")
        )
        assertTrue(
            "all disk shapes, through the key helpers (detail / railenrich / hero)",
            fn.contains("detailDiskKey(key)") &&
                fn.contains("railDetailKey(key)") &&
                fn.contains("heroProjectionDiskKey(key)")
        )
        assertFalse(
            "a wipe would re-fetch the whole working set - the detail cache is shared " +
                "across profiles and surfaces",
            fn.contains("detailCache.clear()")
        )
        assertFalse(
            "forcing a fetch cannot work while TMDB is parked, which is the case the " +
                "poison outlives its TTL in",
            fn.contains("forceRefresh")
        )
    }

    @Test
    fun `the repair is cert-aware, not a one-shot flag`() {
        val repairs = source(REPAIRS)
        assertTrue(
            "South Park's series row and the value it must not keep",
            repairs.contains("tmdbId = 2190") &&
                repairs.contains("badCertification = \"TV-Y\"")
        )
        assertTrue(
            "it reads the CACHED row (no request) and compares the certification",
            repairs.contains("cachedDetailByTmdbId(") &&
                repairs.contains("certificationUsOnly(") &&
                repairs.contains("region = AppRegion.selected(context)") &&
                repairs.contains("if (certification != row.badCertification) return@forEach")
        )
        assertFalse(
            "a persisted 'done' marker would be written before the upstream correction " +
                "and then never repair the row again - the bad value is what retires the entry",
            repairs.contains("putInt(")
        )
    }

    @Test
    fun `startup applies the repair off the launch path`() {
        val app = source(APP)
        assertTrue(
            "the repair runs from the startup scope, not the first frame",
            app.contains("startupScope.launch {") &&
                app.contains(".run(this@MainApplication)")
        )
        assertTrue(
            "and an isolated failure is reported, not thrown at the launcher",
            app.contains("\"source\" to \"startup.tmdbCacheRepair\"")
        )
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
        throw IllegalStateException("no src/main/java above ${System.getProperty("user.dir")}")
    }

    private companion object {
        const val REPO = "com/kennyb1201/kbstream/data/tmdb/TmdbRepository.kt"
        const val REPAIRS = "com/kennyb1201/kbstream/data/tmdb/TmdbCacheRepairs.kt"
        const val APP = "com/kennyb1201/kbstream/MainApplication.kt"
    }
}
