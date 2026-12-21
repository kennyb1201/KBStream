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
        tmdbId = 1,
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
    fun `shell reset clears stale targets without invoking callbacks and superseded dismiss loses focus`() {
        val host = PosterMenuHostState()
        var listFocus = 0
        var ratingFocus = 0
        host.openListPicker(listTarget, invokerKey = "card_a", onReturnFocus = { listFocus += 1 })
        assertTrue(host.invokerMatches("card_a"))
        host.clearForShellReset()
        assertNull(host.libraryPickTarget)
        assertNull(host.ratingTarget)
        assertNull(host.lastInvokerKey)
        assertEquals(0, listFocus)

        host.openRating(ratingTarget, invokerKey = "old", onReturnFocus = { ratingFocus += 1 })
        host.openListPicker(listTarget, invokerKey = "new", onReturnFocus = { listFocus += 1 })
        host.clearRating()
        assertEquals(0, ratingFocus)
        assertEquals("new", host.lastInvokerKey)
        host.clearListPicker()
        assertEquals(1, listFocus)
        assertNull(host.lastInvokerKey)
    }

    @Test
    fun `exactly one app-level host provider exists and no screen composes a host`() {
        val root = findMainRoot()
        val sources = root.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        val compositions = sources.filter { file ->
            file.name != "PosterMenuHost.kt" && file.readText().contains("PosterMenuHost(")
        }.map { it.name }
        assertEquals(listOf("MainActivity.kt"), compositions)
        val providers = sources.filter { file ->
            file.readText().replace(Regex("\\s+"), " ").contains("LocalPosterMenuHost provides")
        }.map { it.name }
        assertEquals(listOf("MainActivity.kt"), providers)
    }

    @Test
    fun `both menu twins dispatch list and rating rows through the shared host`() {
        val root = findMainRoot()
        val tv = File(root, "ui/components/PosterContextMenu.kt").readText()
        val phone = File(root, "ui/components/touch/TouchContextMenu.kt").readText()
        listOf(tv, phone).forEach { source ->
            assertTrue(source.contains("LocalPosterMenuHost.current"))
            assertTrue(source.contains("host.openListPicker(target"))
            assertTrue(source.contains("host.openRating(target"))
            assertTrue(source.contains("host.noteStoreRevision()"))
        }
        val host = File(root, "ui/components/PosterMenuHost.kt").readText()
        assertTrue(host.contains("fun clearListPicker("))
        assertTrue(host.contains("fun clearRating("))
        assertTrue(File(root, "MainActivity.kt").readText().contains("rememberPosterMenuHostState()"))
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
