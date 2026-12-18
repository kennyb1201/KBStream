package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch A of the fourth-round spec (P3, spec 2026-12-18):
 * main-thread CPU in HomeViewModel.
 */
class BatchAFourthRoundContractTest {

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

    private val homeVm by lazy {
        source("com/kennyb1201/kbstream/ui/home/HomeViewModel.kt")
    }
    private val arrivals by lazy {
        source("com/kennyb1201/kbstream/ui/home/ContinueWatchingArrivals.kt")
    }
    private val tmdb by lazy {
        source("com/kennyb1201/kbstream/data/tmdb/TmdbRepository.kt")
    }

    @Test
    fun `season disk parse runs off the caller thread`() {
        assertTrue(
            "season disk JSON decode must use the off-main parser",
            squash(tmdb).contains(
                "val parsed = parseJsonOffMain(seasonEpisodesJsonAdapter, diskCached.json)"
            )
        )
        assertFalse(
            "no inline season adapter parse on the caller thread",
            tmdb.contains("seasonEpisodesJsonAdapter.fromJson(diskCached.json)")
        )
    }

    @Test
    fun `pinned snapshot load runs on Dispatchers Default`() {
        assertTrue(
            "pinned snapshot load is wrapped off Main",
            squash(homeVm).contains(
                "withContext(Dispatchers.Default) { HomePinnedSnapshot.load("
            )
        )
    }

    @Test
    fun `cache writes are queued and flushed at playback and profile boundaries`() {
        val flat = squash(tmdb)
        assertTrue("cacheJson enqueues instead of awaiting DAO", flat.contains("pendingJsonWrites.add("))
        assertTrue("drain batches through upsertAll", flat.contains("tmdbJsonCacheDao.upsertAll(batch)"))
        assertTrue("boundary flush exists", flat.contains("suspend fun flushJsonCacheWrites()"))
        assertTrue(
            "profile switch flushes",
            homeVm.contains("tmdbRepository.flushJsonCacheWrites()")
        )
        val activity = source("com/kennyb1201/kbstream/MainActivity.kt")
        assertTrue(
            "playback launch flushes",
            activity.contains("TmdbRepository.getInstance(context).flushJsonCacheWrites()")
        )
    }

    @Test
    fun `memory cache pruning is throttled and only runs over cap`() {
        val flat = squash(tmdb)
        assertTrue(flat.contains("PRUNE_MIN_INTERVAL_MS"))
        assertTrue(flat.contains("if (!overCap) return"))
        assertTrue(flat.contains("if (now - lastPruneAtMs < PRUNE_MIN_INTERVAL_MS) return"))
        assertTrue(homeVm.contains("SHOW_SEASON_PRUNE_INTERVAL_MS"))
    }

    @Test
    fun `local CW enrich publishes share the arrival coalescer`() {
        val start = arrivals.indexOf("suspend fun publishLocalCards(")
        val end = arrivals.indexOf("suspend fun arriveLocalAdvance(", start)
        assertTrue(start >= 0 && end > start)
        val body = arrivals.substring(start, end)
        assertTrue(body.contains("arrivalSeq.incrementAndGet()"))
        assertTrue(body.contains("coalesceMs"))
        assertTrue(body.contains("seq != arrivalSeq.get()"))
    }

    @Test
    fun `main-looper watchdog reports count and worst block`() {
        val perf = source("com/kennyb1201/kbstream/data/reporting/PerfTrace.kt")
        assertTrue(perf.contains("MAIN_LOOP_WINDOW_MS = 15_000L"))
        assertTrue(perf.contains("MAIN_BLOCK_THRESHOLD_MS = 50L"))
        assertTrue(perf.contains("blocks50="))
        val app = source("com/kennyb1201/kbstream/MainApplication.kt")
        assertTrue(app.contains("PerfTrace.installMainLooperWatchdog()"))
        val diagnostics = source("com/kennyb1201/kbstream/data/reporting/Diagnostics.kt")
        assertTrue(diagnostics.contains("PerfTrace.mainLooperLine()"))
    }
}
