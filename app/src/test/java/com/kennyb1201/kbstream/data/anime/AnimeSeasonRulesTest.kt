package com.kennyb1201.kbstream.data.anime

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** F2 of the 2026-12-16 spec: season-aware anime progress identity. */
class AnimeSeasonRulesTest {

    @Test
    fun `cache key includes the season and year and count`() {
        val s1 = AnimeSeasonRules.cacheKey("mobpsycho100", 1, 2016, 12)
        val s2 = AnimeSeasonRules.cacheKey("mobpsycho100", 2, 2019, 13)
        assertTrue(s1 != s2)
        assertTrue(s1.contains("|s1|"))
        assertTrue(s2.contains("|s2|"))
    }

    @Test
    fun `progress never regresses and completes only at the entry total`() {
        assertEquals(5, AnimeSeasonRules.maxProgress(5, 2))
        assertEquals(5, AnimeSeasonRules.maxProgress(null, 5))
        assertTrue(AnimeSeasonRules.isCompleted(12, 12))
        assertFalse(AnimeSeasonRules.isCompleted(12, 13))
        assertFalse(AnimeSeasonRules.isCompleted(12, null))
        assertEquals(13, AnimeSeasonRules.entryTotal(13, 12))
        assertEquals(12, AnimeSeasonRules.entryTotal(null, 12))
    }

    @Test
    fun `season markers parse common suffixes`() {
        assertEquals(2, AnimeSeasonRules.seasonMarker("Show Season 2"))
        assertEquals(2, AnimeSeasonRules.seasonMarker("Show 2nd Season"))
        assertEquals(3, AnimeSeasonRules.seasonMarker("Show Part 3"))
        assertNull(AnimeSeasonRules.seasonMarker("Show"))
    }

    @Test
    fun `season two selects the season two entry and rejects ambiguity`() {
        val s1 = AnimeSeasonRules.SeasonCandidate("1", listOf("Show"), episodes = 12, seasonYear = 2019)
        val s2 = AnimeSeasonRules.SeasonCandidate("2", listOf("Show Season 2"), episodes = 12, seasonYear = 2022)
        val picked = AnimeSeasonRules.pickSeasonCandidate(listOf(s1, s2), "Show", 2, 2022, 12)
        assertNotNull(picked)
        assertEquals("2", picked!!.id)

        val ambiguous = AnimeSeasonRules.pickSeasonCandidate(
            listOf(s1, s2, AnimeSeasonRules.SeasonCandidate("3", listOf("Show Season 2"))),
            "Show",
            2
        )
        assertNull("an ambiguous season writes nothing", ambiguous)
    }

    @Test
    fun `same title different shows do not share a season identity`() {
        val a = AnimeSeasonRules.SeasonCandidate("1", listOf("Show"), episodes = 12, seasonYear = 2019)
        val b = AnimeSeasonRules.SeasonCandidate("2", listOf("Show"), episodes = 12, seasonYear = 2024)
        assertNull(AnimeSeasonRules.pickSeasonCandidate(listOf(a, b), "Show", 2, null, 12))
        assertEquals("2", AnimeSeasonRules.pickSeasonCandidate(listOf(a, b), "Show", 2, 2024, 12)?.id)
    }

    @Test
    fun `wiring pins the season identity, queue fields, gate and detail consumption`() {
        val root = findSourceRoot()
        fun src(rel: String) = File(root, rel).readText()
        val hub = src("com/kennyb1201/kbstream/data/anime/AnimeIdHub.kt")
        val queue = src("com/kennyb1201/kbstream/data/library/TasteRatingQueue.kt")
        val submission = src("com/kennyb1201/kbstream/data/library/TasteRatingSubmission.kt")
        val detail = src("com/kennyb1201/kbstream/ui/detail/DetailViewModel.kt")
        val mobile = src("com/kennyb1201/kbstream/ui/mobile/DetailScreenMobile.kt")
        val player = src("com/kennyb1201/kbstream/ui/player/NativePlayerActivity.kt")

        assertTrue(hub.contains("AnimeSeasonRules.cacheKey("))
        assertTrue(hub.contains("season: Int = 1"))
        assertTrue(hub.contains("anilistSequelNode("))
        assertTrue(hub.contains("if (malId == null) {"))
        assertTrue(hub.contains("season unresolved"))
        assertTrue(queue.contains("val season: Int = 1"))
        assertTrue(queue.contains("val remoteId: String = \"\""))
        assertTrue(queue.contains("val entryTotal: Int? = null"))
        assertTrue(queue.contains("val explicitUnmark: Boolean = false"))
        assertTrue(submission.contains("remoteId = entry.remoteId"))
        assertTrue(submission.contains("entry.entryTotal ?: entry.totalEpisodes"))
        assertTrue(detail.contains("AnimeProgressReader.read("))
        assertTrue(detail.contains("_animeWatchedEpisodes.value"))
        assertTrue(mobile.contains("animeIdentity.averageScore") || mobile.contains("aniListScoreLabel(animeIdentity.averageScore)"))
        assertTrue(player.contains("AnimeDetect.isAnimeForLaunch("))
        assertTrue(player.contains("season = season ?: 1"))
    }

    private fun findSourceRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java")
                if (candidate.isDirectory) return candidate
            }
            dir = dir.parentFile
        }
        throw AssertionError("main source root not found")
    }
}
