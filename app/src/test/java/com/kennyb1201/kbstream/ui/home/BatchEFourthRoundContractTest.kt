package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch E of the fourth-round spec (P6: hero uncached). */
class BatchEFourthRoundContractTest {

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
    fun `bulk pause while hero active outranks bulk for the whole wait`() {
        val lane = read("com/kennyb1201/kbstream/ui/home/HeroLane.kt")
        assertTrue(lane.contains("BULK_PAUSE_WHILE_HERO_ACTIVE"))
        assertTrue(lane.contains("HERO_LANE_MAX_WAIT_MS = 6_000L"))
        assertTrue(lane.contains("HERO_LANE_STALE_MS = 15_000L"))
        assertTrue(lane.contains("awaitIdleFor"))
    }

    @Test
    fun `detail and hero projection seed artwork and avoid images`() {
        val repo = read("com/kennyb1201/kbstream/data/tmdb/TmdbRepository.kt")
        val heroArt = read("com/kennyb1201/kbstream/data/tmdb/TmdbHeroArtworkRepository.kt")
        val api = read("com/kennyb1201/kbstream/data/tmdb/TmdbApiService.kt")
        assertTrue(repo.contains("getHeroProjectionByTmdbId"))
        assertTrue(repo.contains("TmdbHeroArtworkRepository.seedFromDetail("))
        assertTrue(heroArt.contains("home.heroImagesAvoided"))
        assertTrue(api.contains("MOVIE_HERO"))
        assertTrue(api.contains("TV_HERO"))
        assertTrue(
            "the projection comment names the hero appends",
            repo.replace(Regex("\\s*\\*\\s*"), " ").replace(Regex("\\s+"), " ")
                .contains("appends the hero reads")
        )
    }

    @Test
    fun `hero projection never marks the full detail cache`() {
        val repo = read("com/kennyb1201/kbstream/data/tmdb/TmdbRepository.kt")
        val body = repo.substringAfter("suspend fun getHeroProjectionByTmdbId(")
            .substringBefore("/**\n     * [getDetailByTmdbId], with the MISS KIND kept")
        assertTrue(body.contains("TmdbAppend.TV_HERO"))
        // Batch A of the hero row-lag fix (2026-12-18): the projection may
        // READ the full detail cache and write its own bounded projection
        // cache (memory + disk), but it must never write the full cache or the
        // full detail disk row.
        assertTrue(!body.contains("detailCache[key] ="))
        assertTrue(!body.contains("detailDiskKey(key),"))
        assertTrue(body.contains("heroProjectionCache[key] ="))
        assertTrue(body.contains("heroProjectionDiskKey(key)"))
    }
}
