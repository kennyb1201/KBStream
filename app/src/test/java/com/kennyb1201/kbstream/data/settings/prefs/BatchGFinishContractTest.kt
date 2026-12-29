package com.kennyb1201.kbstream.data.settings.prefs

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch G (fifth sweep, finish partials): coalescing, guide batching, bounded reads. */
class BatchGFinishContractTest {

    @Test
    fun `datastore drains queued batches into one merged edit`() {
        val prefs = read("com/kennyb1201/kbstream/data/settings/prefs/DataStorePrefs.kt")
        assertTrue(prefs.contains("PreferenceWriteMerge.coalesce(batch.map { it.batch })"))
        assertTrue(prefs.contains("batch += writes.tryReceive().getOrNull() ?: break"))
        assertTrue(
            "durability completions run only after the merged edit (or its failure)",
            prefs.contains("batch.forEach { it.done?.complete(ok) }")
        )
        assertTrue(
            "cancelled merged edit releases every caller with false",
            prefs.contains("batch.forEach { it.done?.complete(false) }")
        )
    }

    @Test
    fun `guide query batches are larger and the constants change together`() {
        val repo = read("com/kennyb1201/kbstream/data/iptv/IptvRepository.kt")
        assertTrue(repo.contains("PROGRAM_QUERY_BATCH_SIZE = 200"))
        assertTrue(
            repo.contains(
                "MAX_PROGRAM_ROWS_PER_BATCH =\n" +
                    "            PROGRAM_QUERY_BATCH_SIZE * PROGRAMS_PER_CHANNEL_TARGET"
            )
        )
        assertTrue(repo.contains("programKeys.distinct().chunked(PROGRAM_QUERY_BATCH_SIZE)"))
        assertTrue(repo.contains("channelIds.chunked(PROGRAM_QUERY_BATCH_SIZE)"))
    }

    @Test
    fun `launcher and completed-series reads are bounded`() {
        val dao = read("com/kennyb1201/kbstream/data/history/WatchHistoryDao.kt")
        val launcher = dao.substringAfter("suspend fun getResumeRowsForLauncher").substringBefore("}") 
        assertTrue("launcher query has no limit", launcher.isNotEmpty())
        val launcherAnnotation = dao.substringBefore("suspend fun getResumeRowsForLauncher")
            .substringAfterLast("@Query(")
        assertTrue("launcher read is capped", launcherAnnotation.contains("LIMIT 100"))
        val completedAnnotation = dao.substringBefore("suspend fun getCompletedSeriesRows")
            .substringAfterLast("@Query(")
        assertFalse(
            "Batch F2: completed-series read is paged, not capped at LIMIT 500",
            completedAnnotation.contains("LIMIT 500")
        )
        assertTrue(
            "and the wrapper pages the named page size until exhausted",
            dao.contains("suspend fun getCompletedSeriesRows()") &&
                dao.contains("getCompletedSeriesRowsPaged(COMPLETED_SERIES_PAGE_SIZE, offset)") &&
                dao.contains("internal const val COMPLETED_SERIES_PAGE_SIZE")
        )

        val home = read("com/kennyb1201/kbstream/ui/home/HomeViewModel.kt")
        assertFalse(
            "launcher republish on Home must use the bounded resume window",
            home.contains("watchHistoryRepository.getAll()")
        )
        assertTrue(home.contains("watchHistoryRepository.getResumeRowsForLauncher()"))

        val sync = read("com/kennyb1201/kbstream/data/sync/SupabaseSync.kt")
        assertFalse("sync launcher republish must not read whole history", sync.contains("db.watchHistoryDao().getAll()"))
        assertTrue(sync.contains("db.watchHistoryDao().getResumeRowsForLauncher()"))
        assertTrue(
            "sync override point lookup uses indexed getByKey",
            sync.contains("val local = dao.getByKey(key)") && !sync.contains("dao.getAll().firstOrNull")
        )

        val diagnostics = read("com/kennyb1201/kbstream/data/reporting/Diagnostics.kt")
        assertTrue(diagnostics.contains("db.watchedStatusDao().count()"))
        assertTrue(diagnostics.contains("db.watchHistoryDao().count()"))
        assertFalse(diagnostics.contains("db.watchedStatusDao().getAll().size"))

        val sweep = read("com/kennyb1201/kbstream/data/sync/PoisonSweep.kt")
        assertTrue("partial marker clear is one SQL delete", sweep.contains("dao.deletePartiallyWatched()"))
        assertFalse(sweep.contains("dao.getAll().filter { it.isPartiallyWatched && !it.isWatched }"))
    }

    private fun read(path: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in prefixes) {
                val candidate = File(dir, "${prefix}src/main/java/$path")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $path")
    }
}
