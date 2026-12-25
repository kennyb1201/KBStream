package com.kennyb1201.kbstream.ui.library

import com.kennyb1201.kbstream.ui.home.upcomingLegCacheKey
import java.io.File
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch A (spec 2026-12-22): profile/ceiling stamps, generation gates, spoiler-free, hidden live filter. */
class CalendarUpcomingBatchAContractTest {

    @Test
    fun `calendar publish and cache writes are generation gated`() {
        val source = source("com/kennyb1201/kbstream/ui/library/LibraryCalendarViewModel.kt")
        assertTrue(
            source.contains("if (generation != calendarGeneration) return\n        _uiState.value = _uiState.value.copy(")
        )
        val forget = source.substringAfter("private fun forgetEverything()").substringBefore("private suspend fun loadShowIds")
        assertTrue(forget.contains("buildJob?.cancel()"))
        assertTrue(forget.contains("watchedJob?.cancel()"))
        assertTrue(forget.contains("animeHeldEntries.clear()"))
        assertTrue(forget.contains("_uiState.value = LibraryCalendarUiState()"))
        assertTrue(source.contains("HiddenTitles.version.collect"))
    }

    @Test
    fun `upcoming leg cache key includes profile and kids ceiling`() {
        assertNotEquals(
            upcomingLegCacheKey("a", null),
            upcomingLegCacheKey("a", 7)
        )
        assertNotEquals(
            upcomingLegCacheKey("a", 7),
            upcomingLegCacheKey("b", 7)
        )

        val home = source("com/kennyb1201/kbstream/ui/home/HomeViewModel.kt")
        assertTrue(home.contains("val cacheKey = upcomingLegCacheKey(profileId, ceilingAtStart)"))
        assertTrue(home.contains("cacheKey == caughtUpUpcomingCacheKey"))
        assertTrue(home.contains("cacheKey == localCaughtUpUpcomingCacheKey"))
        assertTrue(home.contains("epochAtStart == upcomingBuildEpoch"))
        val changed = home.substringAfter("private fun onKidsCeilingChanged()").substringBefore("private fun observeAddonChanges")
        assertTrue(changed.contains("upcomingInvalidation.value += 1"))
        assertTrue(changed.contains("caughtUpUpcomingCacheKey = null"))
    }

    @Test
    fun `calendar rows and reminder menu honor spoiler-free`() {
        val pane = source("com/kennyb1201/kbstream/ui/library/LibraryCalendarPane.kt")
        assertTrue(pane.contains("SpoilerFree.hidesIdentity"))
        assertTrue(pane.contains("episode.episodeTitle.takeUnless { hideEpisodeTitle }"))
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
        throw AssertionError("main source root not found")
    }
}
