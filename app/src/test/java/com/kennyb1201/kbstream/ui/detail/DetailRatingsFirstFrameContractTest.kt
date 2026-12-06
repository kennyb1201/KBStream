package com.kennyb1201.kbstream.ui.detail

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Detail paints known ratings on its first frame (spec 2026-12-06).
 *
 * The ratings strip used to arrive with the MDBList fetch - a request that
 * cannot land before the first frame - so a page the viewer had just been on
 * still painted without it and grew a row of chips a round trip later. The
 * last answer is now kept (see MdbListRatingsCache) and seeded from at load;
 * the fetch still runs and still replaces it.
 *
 * This pins the two joins: the seed in `load`, and the fetch storing what it
 * learned under both id spellings so the next visit hits whichever it opens
 * with.
 */
class DetailRatingsFirstFrameContractTest {

    private val viewModel by lazy {
        File(findMainSourceRoot(), "$DETAIL/DetailViewModel.kt").readText()
    }
    private val enrichment by lazy {
        File(findMainSourceRoot(), "$DETAIL/DetailRatingEnrichment.kt").readText()
    }

    @Test
    fun `load seeds the strip from the cache under the kids-profile gate`() {
        assertTrue(
            "the seed is read at load, for the title being opened",
            viewModel.contains("MdbListRatingsCache.lookup(id, normalizedType)")
        )
        assertTrue(
            "and it is gated exactly like the caller's meta: a profile that may " +
                "block the title is not handed its ratings",
            viewModel.contains("_mdbListRatings.value = if (ceilingAtLoad == null) {")
        )
        assertFalse(
            "the reset no longer leaves the strip empty until the request answers",
            viewModel.contains("_collection.value = null\n        _mdbListRatings.value = null")
        )
    }

    @Test
    fun `the fetch still runs and refreshes the cache under both spellings`() {
        val ratings = enrichment.substringAfter("fun ratings(vm: DetailViewModel")
        assertTrue(
            "a known answer is painted while the live one is in flight",
            ratings.contains("MdbListRatingsCache.lookup(queryId, normalizedType)")
        )
        assertTrue(
            "the request is not skipped - this is a paint cache, not a request cache",
            ratings.contains("val ratings = MdbListClient.fetchRatings(")
        )
        assertTrue(
            "the resolved id is stored",
            ratings.contains("MdbListRatingsCache.remember(queryId, normalizedType, ratings)")
        )
        assertTrue(
            "and so is the route/card spelling, so either one hits next time",
            ratings.contains("MdbListRatingsCache.remember(rawId, normalizedType, ratings)")
        )
    }

    private fun findMainSourceRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found above ${System.getProperty("user.dir")}")
    }

    private companion object {
        const val DETAIL = "com/kennyb1201/kbstream/ui/detail"
    }
}
