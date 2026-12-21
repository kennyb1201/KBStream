package com.kennyb1201.kbstream.ui.components

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch D2: one host state owns list/rating targets, reminder revision and Back. */
class BatchDMenuHostTest {

    private val listTarget = LibraryAddTarget(
        mediaType = "movie",
        imdbId = "tt1",
        tmdbId = "1",
        title = "Seed",
        year = 2026,
        posterUrl = null
    )

    private val ratingTarget = HideTarget(
        title = "Seed",
        mediaType = "movie",
        posterUrl = null,
        ids = listOf("tt1", "1"),
        year = 2026
    )

    @Test
    fun `host opens and clears the list picker and rating dialog from one owner`() {
        val host = PosterMenuHostState()
        assertNull(host.libraryPickTarget)
        assertNull(host.ratingTarget)

        host.openListPicker(listTarget)
        host.openRating(ratingTarget)
        assertSame(listTarget, host.libraryPickTarget)
        assertSame(ratingTarget, host.ratingTarget)

        val before = host.revision
        host.noteStoreRevision()
        assertEquals(before + 1, host.revision)

        host.clearListPicker()
        host.clearRating()
        assertNull(host.libraryPickTarget)
        assertNull(host.ratingTarget)
    }

    @Test
    fun `both menu twins dispatch list and rating rows through the shared host`() {
        val root = findMainRoot()
        val tv = File(root, "ui/components/PosterContextMenu.kt").readText()
        val phone = File(root, "ui/components/touch/TouchContextMenu.kt").readText()
        listOf(tv, phone).forEach { source ->
            assertTrue(source.contains("rememberPosterMenuHostState()"))
            assertTrue(source.contains("host.openListPicker(target)"))
            assertTrue(source.contains("host.openRating(target)"))
            assertTrue(source.contains("host.clearListPicker()"))
            assertTrue(source.contains("host.clearRating()"))
            assertTrue(source.contains("host.noteStoreRevision()"))
        }
        val host = File(root, "ui/components/PosterMenuHost.kt").readText()
        assertTrue(host.contains("fun PosterMenuHost("))
        assertTrue(host.contains("TvTitleRatingDialog("))
        assertTrue(host.contains("TouchTitleRatingDialog("))
        assertTrue(host.contains("LibraryAddToListDialog("))
    }

    private fun findMainRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            for (prefix in listOf("", "app/")) {
                val candidate = File(dir, "${prefix}src/main/java/com/kennyb1201/kbstream")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main root not found")
    }
}
