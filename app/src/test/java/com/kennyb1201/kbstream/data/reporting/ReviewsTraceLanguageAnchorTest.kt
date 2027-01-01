package com.kennyb1201.kbstream.data.reporting

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Reviews paste line (Batch C1): leg counts before/after filter, the language
 * parameter sent, filtered count and entry/user anchor index/scroll - counts
 * only, never titles, review text or client ids.
 */
class ReviewsTraceLanguageAnchorTest {

    @Test
    fun `summary carries pre post filter counts language and anchor state`() {
        ReviewsTrace.reset()
        assertNull(ReviewsTrace.summary())

        ReviewsTrace.beginLoad()
        ReviewsTrace.noteTmdb(3)
        ReviewsTrace.noteTrakt(12)
        ReviewsTrace.noteLanguageFence(
            language = "en-US",
            targetLanguage = "en",
            englishOnly = true,
            filtered = 4
        )
        ReviewsTrace.noteLegCounts(tmdbPre = 3, tmdbPost = 2, traktPre = 20, traktPost = 18)
        ReviewsTrace.noteAnchor(index = 0, scroll = 0)

        val line = ReviewsTrace.summary().orEmpty()
        assertTrue(line.startsWith("reviews: tmdb=3 trakt=12"))
        assertTrue(line.contains("lang=en-US"))
        assertTrue(line.contains("target=en"))
        assertTrue(line.contains("englishOnly=1"))
        assertTrue(line.contains("filtered=4"))
        assertTrue(line.contains("tmdbPre=3"))
        assertTrue(line.contains("tmdbPost=2"))
        assertTrue(line.contains("traktPre=20"))
        assertTrue(line.contains("traktPost=18"))
        assertTrue(line.contains("anchor=0"))
        assertTrue(line.contains("scroll=0"))
        assertFalse("no review text or client ids", line.contains("trakt:"))
        ReviewsTrace.reset()
        assertNull(ReviewsTrace.summary())
    }

    @Test
    fun `wiring records leg counts and entry anchor counts only`() {
        val vm = source("ui/detail/DetailViewModel.kt")
        assertTrue(
            "the publish records both legs pre/post filter counts",
            vm.contains("ReviewsTrace.noteLegCounts(") &&
                vm.contains("tmdbPre = rawTmdb.size") &&
                vm.contains("tmdbPost = tmdbFilter.kept.size") &&
                vm.contains("traktPre = rawTrakt.size") &&
                vm.contains("traktPost = traktFilter.kept.size")
        )
        val tv = source("ui/detail/DetailScreen.kt")
        val phone = source("ui/mobile/DetailScreenMobile.kt")
        listOf("TV" to tv, "phone" to phone).forEach { (name, src) ->
            assertTrue(
                "$name records the anchor index/scroll on entry",
                src.contains("ReviewsTrace.noteAnchor(index = 0, scroll = 0)")
            )
            assertTrue(
                "$name records the user-initiated anchor scroll",
                src.contains("ReviewsTrace.noteAnchor(index = index, scroll = 0)")
            )
        }
    }

    private fun source(relative: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate =
                    File(dir, "${prefix}src/main/java/com/kennyb1201/kbstream/$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source not found above ${System.getProperty("user.dir")}: $relative")
    }
}
