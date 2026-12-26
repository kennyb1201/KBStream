package com.kennyb1201.kbstream.ui.home

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * CW card-info audit (2026-12-26): stripped cards after the smoothness and
 * exit-delta rounds.
 *
 * Covers the five paths that dropped data: advance resolve near-only, resume
 * rows discarding fetched episode titles, merge dropping display fields,
 * paused/seed cards not enriching, and the snapshot freezing before enrichment.
 */
class CwCardInfoAuditTest {

    private fun source(relative: String): String {
        val prefixes = listOf("", "app/")
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            prefixes.forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java/$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        throw AssertionError("source missing: $relative")
    }

    private val vm by lazy {
        source("com/kennyb1201/kbstream/ui/home/HomeViewModel.kt")
    }

    private fun member(name: String): String =
        vm.substringAfter("private suspend fun $name(")
            .substringBefore("\n    /**")

    @Test
    fun `advance resolve only runs near-only when the full season map is cached`() {
        val builder =
            vm.substring(
                vm.indexOf("private suspend fun buildLocalNextUpItem("),
                vm.indexOf("private fun localAdvanceItem(")
            )

        assertTrue(
            "the cache check decides near-only",
            builder.contains("val fullSeasonMapCached =") &&
                builder.contains("showSeasonEpisodesCache[tmdbId]")
        )
        val nearStart = builder.indexOf("nearPositionOnly = true")
        assertTrue("near-only remains for a cached full map", nearStart >= 0)
        assertTrue(
            "full resolve remains the fallback and fills counts",
            builder.contains("nearPositionOnly = false")
        )
        assertTrue(
            "the near-only branch is guarded by the full-map cache",
            builder.indexOf("if (fullSeasonMapCached)") < nearStart
        )
    }

    @Test
    fun `resume rows keep the episode title and overview fetched from the listing`() {
        val row =
            vm.substring(
                vm.indexOf("var episodeTitleFromListing"),
                vm.indexOf("if (zombieRow) return@cwLocalItemsIncrementally null")
            )

        assertTrue(
            "matched episode name is stored",
            row.contains("matchedEpisode?.name?.takeIf { it.isNotBlank() }")
        )
        assertTrue(
            "matched episode overview is stored",
            row.contains("matchedEpisode?.overview?.takeIf { it.isNotBlank() }")
        )
        assertTrue(
            "card title falls back to the listing title",
            row.contains("?: episodeTitleFromListing")
        )
        assertTrue(
            "card description falls back to the listing overview",
            row.contains("?: episodeDescriptionFromListing")
        )
    }

    @Test
    fun `paused cards run the shared enrichment helper`() {
        val trakt = member("buildTraktUpNextItem")
        val mdblist = member("buildMdbListUpNextItem")

        assertTrue(
            "Trakt paused card is enriched before return",
            trakt.contains("return enrichCwCard(")
        )
        assertTrue(
            "MDBList paused card is enriched before return",
            mdblist.contains("return enrichCwCard(")
        )
        assertTrue(
            "the helper fetches the exact season listing for the card episode",
            vm.contains("leg = \"home.cw\"")
        )
    }

    @Test
    fun `exit delta keeps the enriched card's display fields`() {
        val seedBranch =
            vm.substringAfter("source == \"seed\" && cwExitDeltaAllowed && !PlaybackPresence.isActive")
                .substringBefore("// ── The CW load's trace")

        assertTrue(
            "delta seeds are dressed from the current rail before replacing it",
            seedBranch.contains("val rawDelta = localHistoryDelta(_upNext.value, items)") &&
                seedBranch.contains("carryUpNextDisplayFields(seed, donors)")
        )
    }

    @Test
    fun `snapshot waits for deferred totals and settled card enrichment`() {
        val pass =
            vm.substringAfter("val localCards =")
                .substringBefore("private suspend fun dropSupersededResumeRows(")

        val deferredJoin = pass.indexOf("deferredTotalsJob?.join()")
        val settle = pass.indexOf("enrichSettledCwCards(localCards)")
        val nextUpSnapshot = pass.indexOf("LocalNextUpSnapshot.save(")
        val railSnapshot = pass.indexOf("persistCwCardSnapshot(")

        assertTrue("deferred totals are awaited", deferredJoin >= 0)
        assertTrue("local cards are enriched after that", settle > deferredJoin)
        assertTrue(
            "the advance snapshot is written after enrichment",
            nextUpSnapshot > settle
        )
        assertTrue(
            "the rail snapshot is written last",
            railSnapshot > nextUpSnapshot
        )
        assertTrue(
            "the pass records the deferred job",
            pass.contains("deferredTotalsJob = viewModelScope.launch")
        )
    }

    @Test
    fun `exit delta ignores enriched episode text missing from the seed`() {
        val enriched =
            UpNextItem(
                id = "history:ep1:s1:e1",
                title = "The Show",
                poster = "https://img.example.test/p.jpg",
                badge = UpNextBadge.CONTINUE_WATCHING,
                episodeTitle = "Episode One",
                episodeDescription = "Pilot overview",
                parentId = "tt1",
                parentType = "series",
                season = 1,
                episode = 1,
                historyRowId = "ep1",
                progressPercent = 0.2f,
                startPositionMs = 20_000L
            )
        val seed =
            UpNextItem(
                id = "history:ep1:s1:e1",
                title = "The Show",
                poster = "https://img.example.test/p.jpg",
                badge = UpNextBadge.CONTINUE_WATCHING,
                parentId = "tt1",
                parentType = "series",
                season = 1,
                episode = 1,
                historyRowId = "ep1",
                progressPercent = 0.2f,
                startPositionMs = 20_000L
            )

        assertTrue(localHistoryDelta(listOf(enriched), listOf(seed)).isEmpty())

        val progressed = seed.copy(progressPercent = 0.5f, startPositionMs = 50_000L)
        val delta = localHistoryDelta(listOf(enriched), listOf(progressed))
        assertEquals(1, delta.size)
        val merged = carryUpNextDisplayFields(delta.single(), listOf(enriched))
        assertEquals("Episode One", merged.episodeTitle)
        assertEquals("Pilot overview", merged.episodeDescription)
        assertEquals(50_000L, merged.startPositionMs)
    }

    @Test
    fun `carry helper keeps the seed progress and copies display fields`() {
        val existing =
            UpNextItem(
                id = "history:ep1:s1:e1",
                title = "The Show",
                poster = "https://img.example.test/p.jpg",
                badge = UpNextBadge.CONTINUE_WATCHING,
                showTitle = "The Show",
                episodeTitle = "Episode One",
                episodeDescription = "Pilot overview",
                episodeThumbnail = "https://img.example.test/e1.jpg",
                imdbRating = 7.5,
                tmdbRating = 8.2,
                episodesWatched = 2,
                episodesTotal = 10,
                episodesRemaining = 8,
                parentId = "tt1",
                parentType = "series",
                season = 1,
                episode = 1,
                historyRowId = "ep1",
                tmdbId = 99
            )
        val seed =
            UpNextItem(
                id = "history:ep1:s1:e1",
                title = "The Show",
                poster = null,
                badge = UpNextBadge.CONTINUE_WATCHING,
                parentId = "tt1",
                parentType = "series",
                season = 1,
                episode = 1,
                historyRowId = "ep1",
                progressPercent = 0.5f,
                startPositionMs = 50_000L
            )

        val merged = carryUpNextDisplayFields(seed, listOf(existing))

        assertEquals("Episode One", merged.episodeTitle)
        assertEquals("Pilot overview", merged.episodeDescription)
        assertEquals("https://img.example.test/e1.jpg", merged.episodeThumbnail)
        assertEquals(7.5, merged.imdbRating!!, 0.001)
        assertEquals(8.2, merged.tmdbRating!!, 0.001)
        assertEquals(2, merged.episodesWatched)
        assertEquals(10, merged.episodesTotal)
        assertEquals(8, merged.episodesRemaining)
        assertEquals(99, merged.tmdbId)
        assertEquals(50_000L, merged.startPositionMs)
        assertEquals(0.5f, merged.progressPercent!!, 0.001f)
    }

    @Test
    fun `carry helper does not move episode fields onto a different episode seed`() {
        val existing =
            UpNextItem(
                id = "history:ep1:s1:e1",
                title = "The Show",
                poster = "https://img.example.test/p.jpg",
                badge = UpNextBadge.CONTINUE_WATCHING,
                showTitle = "The Show",
                episodeTitle = "Episode One",
                episodeDescription = "Pilot overview",
                episodeThumbnail = "https://img.example.test/e1.jpg",
                parentId = "tt1",
                parentType = "series",
                season = 1,
                episode = 1,
                historyRowId = "ep1"
            )
        val seed =
            UpNextItem(
                id = "history:ep1:s1:e2",
                title = "The Show",
                poster = null,
                badge = UpNextBadge.CONTINUE_WATCHING,
                parentId = "tt1",
                parentType = "series",
                season = 1,
                episode = 2,
                historyRowId = "ep1"
            )

        val merged = carryUpNextDisplayFields(seed, listOf(existing))

        assertEquals("The Show", merged.showTitle)
        assertEquals("https://img.example.test/p.jpg", merged.poster)
        assertNull(merged.episodeTitle)
        assertNull(merged.episodeDescription)
        assertNull(merged.episodeThumbnail)
    }
}
