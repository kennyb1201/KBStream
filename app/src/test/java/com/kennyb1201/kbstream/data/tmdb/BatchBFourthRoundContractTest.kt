package com.kennyb1201.kbstream.data.tmdb

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch B of the fourth-round spec (P2 + P7, spec 2026-12-18):
 * TMDB duplication + catalog filter.
 */
class BatchBFourthRoundContractTest {

    private val root: File by lazy { findSourceRoot() }

    private fun findSourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in prefixes) {
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }

    private fun source(path: String): String {
        val file = File(root, path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun squash(text: String): String = text.replace(Regex("\\s+"), " ")

    private val tmdb by lazy {
        source("com/kennyb1201/kbstream/data/tmdb/TmdbRepository.kt")
    }
    private val dao by lazy {
        source("com/kennyb1201/kbstream/data/cache/TmdbJsonCacheDao.kt")
    }
    private val meter by lazy {
        source("com/kennyb1201/kbstream/data/tmdb/TmdbLegMeter.kt")
    }

    @Test
    fun `canonical identity coalescing is shared across all three detail paths`() {
        val flat = squash(tmdb)
        assertTrue("canonical in-flight map", flat.contains("canonicalDetailInFlight"))
        assertTrue("type-scoped canonical key", flat.contains("canonicalFetchBaseKey("))
        assertTrue("tmdb id wins once known", flat.contains("\"\$normalizedType:tmdb:\$tmdbId\""))
        assertTrue(
            "detail-by-tmdb joins the canonical entry",
            flat.contains("TmdbLegMeter.recordJoin(\"detailTmdb\")")
        )
        assertTrue(
            "detail-by-imdb joins the canonical entry",
            flat.contains("TmdbLegMeter.recordJoin(\"detailExternal\")")
        )
        assertTrue(
            "enriched joins the canonical entry",
            flat.contains("TmdbLegMeter.recordJoin(\"enriched\")")
        )
        assertFalse(
            "coalescing is in-flight only, not a cache",
            flat.contains("canonicalDetailInFlight[key]?.second")
        )
    }

    @Test
    fun `slim seeds the missing appends without pretending to be full`() {
        val flat = squash(tmdb)
        assertTrue(flat.contains("slimSeedCache"))
        assertTrue(flat.contains("TmdbAppend.MOVIE_FULL_MINUS_SLIM"))
        assertTrue(flat.contains("TmdbAppend.TV_FULL_MINUS_SLIM"))
        assertTrue(flat.contains("mergeSlimSeed(slimSeed)"))
        assertTrue(
            "slim still never enters the full cache",
            tmdb.contains("detailCache[key] = CachedDetail(now, result, DetailCompleteness.FULL)")
        )
    }

    @Test
    fun `negative cache has a six-hour TTL, persists, and can be bypassed`() {
        assertTrue(RESOLUTION_NEGATIVE_TTL_MS == 6L * 60L * 60L * 1000L)
        assertTrue(resolutionNegativeStillHeld(1_000L, 1_000L + 60_000L))
        assertFalse(resolutionNegativeStillHeld(1_000L, 1_000L + RESOLUTION_NEGATIVE_TTL_MS))
        assertFalse(resolutionNegativeStillHeld(0L, 1_000L))
        val flat = squash(tmdb)
        assertTrue(flat.contains("resolutionNegativeHeld("))
        assertTrue(flat.contains("recordResolutionMissPersisted("))
        assertTrue(flat.contains("cacheJson(\"negres:\$key\""))
        assertTrue(flat.contains("if (!forceRefresh && resolutionNegativeHeld("))
        assertTrue(flat.contains("forceRefresh: Boolean = false"))
    }

    @Test
    fun `verdict store is checked before any network resolve`() {
        val canonical = tmdb.substringAfter("private suspend fun canonicalVerdictKey(")
            .substringBefore("private suspend fun knownHomeAvailabilityVerdict(")
        assertTrue(canonical.contains("cachedTmdbId(id, type)"))
        assertFalse(
            "a stored verdict must never trigger /find",
            canonical.contains("resolveTmdbId(")
        )
        val flat = squash(tmdb)
        assertTrue(flat.contains("knownHomeAvailabilityVerdict(normalized, verdictId, today)"))
    }

    @Test
    fun `catalog filter batches verdict reads and dedupes across rails`() {
        assertTrue(dao.contains("fun getByKeys("))
        val flat = squash(tmdb)
        assertTrue(flat.contains("preloadHomeAvailabilityVerdicts("))
        assertTrue(flat.contains("tmdbJsonCacheDao.getByKeys("))
        assertTrue(flat.contains("homeAvailabilityInFlight"))
        assertTrue(flat.contains("TmdbLegMeter.recordJoin(\"verdict\")"))
        assertTrue(flat.contains("items = items.size"))
        assertTrue(flat.contains("distinct = distinctIds"))
    }

    @Test
    fun `permits align under the per-host limit and diagnostics keep the split`() {
        assertTrue(tmdb.contains("private val availabilitySemaphore = Semaphore(permits = 6)"))
        assertTrue(tmdb.contains("private val resolutionSemaphore = Semaphore(permits = 6)"))
        assertTrue(tmdb.contains("private val searchAvailabilitySemaphore = Semaphore(permits = 6)"))
        assertTrue(tmdb.contains("private val pinnedAvailabilitySemaphore = Semaphore(permits = 3)"))
        val flat = squash(meter)
        assertTrue(flat.contains("fun recordJoin("))
        assertTrue(flat.contains("fun recordFindCaller("))
        assertTrue(flat.contains("fun recordNegativeHit("))
        assertTrue(flat.contains("joins="))
        assertTrue(flat.contains("findByCaller="))
        assertTrue(flat.contains("negHits="))
    }
}
