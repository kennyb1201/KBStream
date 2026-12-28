package com.kennyb1201.kbstream.ui.player

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch A: the OpenSubtitles search identity is built in one place, and the
 * picker rows paint the kind the result declares.
 *
 * The live bug this pins was a hand-rolled query string using `season=` and
 * `episode=` while the API expects `season_number`/`episode_number`; unknown
 * parameters were ignored and every episode search became a whole-show search.
 */
class SubtitleSearchIdentityContractTest {

    private fun mainRoot(): File {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found walking up from " + System.getProperty("user.dir"))
    }

    private fun source(path: String): String {
        val file = File(mainRoot(), path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private val helperPath =
        "com/kennyb1201/kbstream/ui/player/SubtitleSearchHelper.kt"

    @Test
    fun `SubtitleSearchHelper is the only OpenSubtitles query construction site`() {
        val sources = mainRoot().walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .toList()
        val builders = sources
            .filter { it.readText().contains("/subtitles?") }
            .map { it.name }
        assertEquals(listOf("SubtitleSearchHelper.kt"), builders)

        val helper = source(helperPath)
        assertTrue("episodes must use season_number", helper.contains("season_number"))
        assertTrue("episodes must use episode_number", helper.contains("episode_number"))
        assertTrue("series ids use parent_imdb_id", helper.contains("parent_imdb_id"))
        assertTrue("tmdb_id must be sent when held", helper.contains("tmdb_id"))
        assertTrue("downloads order must be requested", helper.contains("download_count"))
        assertFalse("the old bare season= parameter is gone", helper.contains("&season="))
        assertFalse("the old bare episode= parameter is gone", helper.contains("&episode="))
    }

    @Test
    fun `manual search, auto-fetch, prefetch and handoff carry one identity`() {
        listOf(
            "com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt",
            "com/kennyb1201/kbstream/ui/player/MpvPlayerActivity.kt",
            "com/kennyb1201/kbstream/ui/player/ExternalPlayerActivity.kt",
            "com/kennyb1201/kbstream/ui/player/SubtitlePrefetch.kt"
        ).forEach { path ->
            assertTrue("$path must build the shared search identity", source(path).contains("subtitleSearchIdentity(") ||
                source(path).contains("SubtitleSearchIdentity("))
        }
        assertTrue(
            "prefetch searches through the corrected builder with its identity",
            source("com/kennyb1201/kbstream/ui/player/SubtitlePrefetch.kt")
                .contains("SubtitleSearchHelper.search(context, identity, language)")
        )
    }

    @Test
    fun `manual result rows paint kind tags in both pickers`() {
        listOf(
            "com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt",
            "com/kennyb1201/kbstream/ui/player/MpvPlayerActivity.kt"
        ).forEach { path ->
            val activity = source(path)
            assertTrue(
                "$path must paint the kind on manual online result rows",
                activity.contains("SubtitleKindRules.tagText(hit)")
            )
        }
    }
}
