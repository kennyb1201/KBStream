package com.kennyb1201.kbstream.ui.detail

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch D (fifth sweep): detail meta probes are staggered and cancel after a winner. */
class BatchDFifthSweepContractTest {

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

    @Test
    fun `meta probes are staggered and cancel at first acceptable answer`() {
        val detail = read("com/kennyb1201/kbstream/ui/detail/DetailViewModel.kt")
        assertTrue(detail.contains("META_PROBE_MAX_CONCURRENT = 2"))
        assertTrue(detail.contains("Semaphore(META_PROBE_MAX_CONCURRENT)"))
        assertTrue(detail.contains("probeGate.withPermit"))
        assertTrue(detail.contains("probes.forEach { (_, probe) -> probe.cancel() }"))
        assertTrue(detail.contains("META_PROBE_CALL_TIMEOUT_MS"))
    }

    @Test
    fun `search publishes titles as movie and tv land and sides fill later`() {
        val vm = read("com/kennyb1201/kbstream/ui/search/SearchViewModel.kt")
        val tv = read("com/kennyb1201/kbstream/ui/search/SearchScreen.kt")
        val mobile = read("com/kennyb1201/kbstream/ui/mobile/SearchScreenMobile.kt")
        assertTrue(vm.contains("val which = select<Int> {"))
        assertTrue(vm.contains("tmdbMoviesDeferred.onAwait { page ->"))
        assertTrue(vm.contains("tmdbTvDeferred.onAwait { page ->"))
        assertTrue(vm.contains("SearchRunTrace.onTitlesPublished(partialMerged.size)"))
        assertTrue(vm.contains("val personJob = async {"))
        assertTrue(vm.contains("sideRails.joinAll()"))
        assertTrue(
            Regex(
                "_results\\.value = emptyList\\(\\)[\\s\\S]{0,160}_actorResults\\.value = emptyList\\(\\)"
            ).containsMatchIn(vm)
        )
        assertTrue(tv.contains("if (searching && totalCount == 0) {"))
        assertTrue(tv.contains("if (results.isNotEmpty() || titlesAvailable > 0) {"))
        assertTrue(tv.contains("if (collectionResults.isNotEmpty()) {"))
        assertTrue(tv.contains("if (actorResults.isNotEmpty()) {"))
        assertTrue(mobile.contains("if (searching && totalCount == 0) {"))
        assertTrue(mobile.contains("if (results.isNotEmpty() || titlesAvailable > 0) {"))
        assertTrue(mobile.contains("if (collectionResults.isNotEmpty()) {"))
        assertTrue(mobile.contains("if (actorResults.isNotEmpty()) {"))
        assertTrue(tv.contains("if (!searching && searchError == null && query.isNotBlank() && totalCount == 0)"))
        assertTrue(mobile.contains("if (!searching && searchError == null && query.isNotBlank() && totalCount == 0)"))
    }

    @Test
    fun `detail tracker legs apply per completion and keep the hold rules`() {
        val detail = read("com/kennyb1201/kbstream/ui/detail/DetailViewModel.kt")
        assertTrue(detail.contains("val simklApply = simklWatched?.let { leg ->"))
        assertTrue(detail.contains("val mdbListApply = mdbListWatched?.let { leg ->"))
        assertTrue(detail.contains("val traktApply = traktWatched?.let { leg ->"))
        assertTrue(detail.contains("val bingecatApply = bingecatWatched?.let { leg ->"))
        assertTrue(detail.contains("listOfNotNull(simklApply, mdbListApply, traktApply, bingecatApply)"))
        assertTrue(detail.contains("listOfNotNull(simklLeg, mdbListLeg, traktLeg, bingecatLeg).awaitAll()"))
        assertTrue(detail.contains("if (parentId != imdbId)"))
        assertTrue(detail.contains("private fun publishWatchedEpisodeKeys("))
    }
}
