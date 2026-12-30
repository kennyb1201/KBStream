package com.kennyb1201.kbstream.ui.home

import com.kennyb1201.kbstream.data.reporting.CwHistoryDiagnostics
import com.kennyb1201.kbstream.data.settings.ResumeAuthority
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Spec 2026-12-29: restore CW counts ("N ep. left" chip + hero X of Y).
 *
 * Batch A: complete-pair gates, independent remaining, show-level donors,
 * show-scoped local totals, per-leg guard degradation, enrichment parity.
 * Batch B: count-presence aggregates in the diagnostics paste.
 */
class CwCountsRestoreTest {

    private fun card(
        id: String = "history:tt1:s2:e3",
        title: String = "The Show",
        parentId: String? = "tt1",
        tmdbId: Int? = 1234,
        source: ResumeSource = ResumeSource.LOCAL,
        watched: Int? = null,
        total: Int? = null,
        remaining: Int? = null,
        episodeTitle: String? = null,
        remainingMinutes: Int? = null,
        season: Int? = 2,
        episode: Int? = 3,
        recency: Long = 0L,
        historyRowId: String? = null
    ) = UpNextItem(
        id = id,
        title = title,
        poster = "https://img.example.test/poster.jpg",
        badge = UpNextBadge.CONTINUE_WATCHING,
        showTitle = title,
        episodeTitle = episodeTitle,
        episodesWatched = watched,
        episodesTotal = total,
        episodesRemaining = remaining,
        remainingMinutes = remainingMinutes,
        parentId = parentId,
        parentType = "series",
        tmdbId = tmdbId,
        season = season,
        episode = episode,
        resumeSource = source,
        recencyTimestamp = recency,
        historyRowId = historyRowId
    )

    @Test
    fun `multi season local resume winner keeps show totals for chip and hero`() {
        val local =
            card(
                id = "history:tt1:s2:e3",
                watched = 22,
                total = 30,
                remaining = 8,
                historyRowId = "row-1"
            ).copy(progressPercent = 0.4f, startPositionMs = 40_000L, recencyTimestamp = 2_000L)

        val result = dedupeAndSortUpNext(listOf(local)).single()

        assertEquals("history:tt1:s2:e3", result.id)
        // Card chip: "N ep. left".
        assertEquals(8, result.episodesRemaining)
        // Hero: "X of Y aired episodes watched".
        assertEquals(22, result.episodesWatchedForDisplay)
        assertEquals(30, result.episodesTotal)
    }

    @Test
    fun `a total-only twin no longer blocks a complete pair and remaining derives`() {
        val totalOnly =
            card(
                id = "simkl:5",
                source = ResumeSource.SIMKL,
                watched = null,
                total = 30,
                remaining = null
            ).copy(
                episodeStreamId = "tmdb:1234:2:3",
                progressPercent = 0.4f,
                startPositionMs = 1L,
                remainingMinutes = 20
            )
        val complete =
            card(
                id = "history:tt1:s2:e3",
                watched = 22,
                total = 30,
                remaining = null,
                historyRowId = "row-1"
            ).copy(progressPercent = 0.4f, startPositionMs = 40_000L)

        val result =
            dedupeAndSortUpNext(
                listOf(totalOnly, complete),
                authority = ResumeAuthority.SIMKL
            ).single()

        assertEquals("simkl:5", result.id)
        assertEquals("A1: complete pair replaces a total-only winner", 22, result.episodesWatched)
        assertEquals(30, result.episodesTotal)
        assertEquals(8, result.episodesRemaining)
        assertEquals(22, result.episodesWatchedForDisplay)
    }

    @Test
    fun `remaining is backfilled independently and never unproven`() {
        assertEquals(7, provenEpisodeRemaining(9, 16))
        assertEquals(0, provenEpisodeRemaining(16, 16))
        assertEquals(0, provenEpisodeRemaining(20, 16))
        assertNull("total alone is not a proven pair", provenEpisodeRemaining(null, 16))
        assertNull("watched alone is not a proven pair", provenEpisodeRemaining(9, null))

        val bareWinner =
            card(
                id = "trakt:next:tt1",
                source = ResumeSource.TRAKT,
                watched = null,
                total = null,
                remaining = null
            )
        val remainingOnlyDonor =
            card(
                id = "history:tt1:s2:e3",
                watched = null,
                total = 16,
                remaining = 7
            )

        val carried =
            dedupeAndSortUpNext(
                listOf(bareWinner, remainingOnlyDonor),
                authority = ResumeAuthority.TRAKT
            ).single()

        assertNull(carried.episodesWatched)
        assertNull(carried.episodesTotal)
        assertEquals("remaining carries regardless of pair", 7, carried.episodesRemaining)
    }

    @Test
    fun `a genuine remaining zero stays zero and is not overwritten by a donor`() {
        val caughtUp =
            card(
                id = "simkl:9",
                source = ResumeSource.SIMKL,
                watched = 16,
                total = 16,
                remaining = 0
            )
        val otherEpisodeDonor =
            card(
                id = "history:tt1:s2:e4",
                watched = 9,
                total = 16,
                remaining = 7,
                episode = 4
            )

        assertEquals(
            0,
            carryClusterEpisodeCounts(caughtUp, listOf(otherEpisodeDonor)).episodesRemaining
        )
        assertEquals(
            0,
            carryUpNextDisplayFields(caughtUp, listOf(otherEpisodeDonor)).episodesRemaining
        )
    }

    @Test
    fun `local resume total is show scoped or null never a season total`() {
        val vm = source("com/kennyb1201/kbstream/ui/home/HomeViewModel.kt")
        val pass =
            vm.substring(
                vm.indexOf("private fun observeUpNext()"),
                vm.indexOf("private suspend fun dropSupersededResumeRows(")
            )
        assertFalse(
            "A3: one season's stored total must never masquerade as the show total",
            pass.contains("entry.totalEpisodesInSeason")
        )
        assertTrue(
            "the local total comes from the shared show-scoped totals",
            pass.contains("val localEpisodesTotal: Int? =") &&
                pass.contains("tmdbEpisodeTotals?.total?.takeIf { it > 0 }")
        )
        assertTrue(
            "remaining derives only from a proven show pair",
            pass.contains("provenEpisodeRemaining(localWatchedCount, localEpisodesTotal)")
        )
    }

    @Test
    fun `trakt answered card keeps trakt counts while simkl and mdblist are parked`() {
        val parked = setOf("simkl", "mdblist")
        assertFalse(cwCountsUnknownForLeg("trakt", parked))
        assertFalse(cwCountsUnknownForLeg("local", parked))
        assertTrue(cwCountsUnknownForLeg("simkl", parked))
        assertTrue(cwCountsUnknownForLeg("mdblist", parked))
        assertTrue("an unresolved id twin degrades the local read", cwCountsUnknownForLeg("local", setOf("twin")))
        assertTrue(cwCountsUnknownForLeg(null, parked))

        val trakt =
            card(
                id = "trakt:next:tt1",
                source = ResumeSource.TRAKT,
                watched = 9,
                total = 16,
                remaining = 7
            )
        val local =
            card(
                id = "history:tt1:s2:e3",
                source = ResumeSource.LOCAL,
                watched = null,
                total = null,
                remaining = null,
                historyRowId = "row-1"
            )
        val result =
            dedupeAndSortUpNext(
                listOf(local, trakt),
                authority = ResumeAuthority.TRAKT
            ).single()

        assertEquals("trakt:next:tt1", result.id)
        assertEquals(9, result.episodesWatched)
        assertEquals(16, result.episodesTotal)
        assertEquals(7, result.episodesRemaining)
        assertEquals(9, result.episodesWatchedForDisplay)
    }

    @Test
    fun `guard degrades only failing leg evidence and enrich wraps tracker-next and simkl`() {
        val vm = source("com/kennyb1201/kbstream/ui/home/HomeViewModel.kt")
        val resolver = vm.substringAfter(
            "private suspend fun resolveSeriesTargetFromSharedWatchedState("
        )
        assertTrue(
            "A4: the resolver takes the card's own source leg",
            resolver.contains("sourceLeg: String? = null")
        )
        assertTrue(
            "A4: the guard consults the failing legs for this show",
            resolver.contains("watchedStateIncompleteLegsByShow[parentId].orEmpty()") &&
                resolver.contains("if (cwCountsUnknownForLeg(sourceLeg, incompleteLegs))")
        )
        assertTrue(
            "A4: preload records the failing legs per show",
            vm.contains("watchedStateIncompleteLegsByShow[parentId] =") &&
                vm.contains("watchedStateIncompleteLegsByShow.clear()")
        )
        assertTrue(
            "each builder passes its own leg",
            vm.contains("sourceLeg = \"local\"") &&
                vm.contains("sourceLeg = \"simkl\"") &&
                vm.contains("sourceLeg = \"mdblist\"") &&
                vm.contains("sourceLeg = diagSource") &&
                vm.contains("sourceLeg = card.resumeSource.name.lowercase()")
        )

        val trackerNext =
            vm.substringAfter("private suspend fun buildTrackerNextEpisodeUpNextItem(")
                .substringBefore("private suspend fun buildSimklUpNextItem(")
        assertTrue(
            "A4: tracker-next leg is enriched like the paused and local legs",
            trackerNext.contains("return enrichCwCard(")
        )
        val simkl =
            vm.substringAfter("private suspend fun buildSimklUpNextItem(")
                .substringBefore("private suspend fun localRealResumePosition(")
        assertTrue(
            "A4: Simkl leg is enriched like the other legs",
            simkl.contains("return enrichCwCard(")
        )
    }

    @Test
    fun `bare twin replacing enriched card survives slot replacement save and cold start`() =
        runBlocking {
            val enriched =
                card(
                    id = "simkl:tt1:1",
                    source = ResumeSource.SIMKL,
                    watched = 9,
                    total = 16,
                    remaining = 7,
                    episodeTitle = "Episode One",
                    remainingMinutes = 22,
                    season = 1,
                    episode = 1,
                    recency = 1_000L
                ).copy(
                    badge = UpNextBadge.NEXT_UP,
                    episodeThumbnail = "https://img.example.test/ep1.jpg"
                )
            val bare =
                enriched.copy(
                    poster = null,
                    showTitle = null,
                    episodeTitle = null,
                    episodeThumbnail = null,
                    episodesWatched = null,
                    episodesTotal = null,
                    episodesRemaining = null,
                    remainingMinutes = null
                )

            val published = mutableListOf<List<UpNextItem>>()
            val saved = mutableListOf<List<UpNextItem>>()
            val arrivals =
                ContinueWatchingArrivals(
                    localCards = emptyList(),
                    resumeAuthority = ResumeAuthority.DEFAULT,
                    previousTrackerCards = listOf(enriched),
                    locallyFinished = { items -> items },
                    dismiss = { items -> items },
                    publish = { items, _ -> published += items },
                    saveFeed = { _, cards -> saved += cards },
                    coalesceMs = 0L
                )

            arrivals.publishLocal()
            arrivals.arrive(TrackerFeed.SIMKL, listOf(bare))

            val replaced = published.last().single()
            assertCountsAndDisplay("slot replacement", replaced)

            assertEquals("the saved slot is the field-unioned card", 1, saved.size)
            val persisted = saved.single().single()
            assertCountsAndDisplay("seed persist", persisted)

            val coldPublished = mutableListOf<List<UpNextItem>>()
            val cold =
                ContinueWatchingArrivals(
                    localCards = emptyList(),
                    resumeAuthority = ResumeAuthority.DEFAULT,
                    previousTrackerCards = emptyList(),
                    feedSeeds = mapOf(TrackerFeed.SIMKL to listOf(persisted)),
                    locallyFinished = { items -> items },
                    dismiss = { items -> items },
                    publish = { items, _ -> coldPublished += items },
                    coalesceMs = 0L
                )
            cold.publishLocal()

            assertCountsAndDisplay("cold start", coldPublished.last().single())
        }

    @Test
    fun `previous rail and snapshot cards are dedupe donors for a bare twin`() {
        val enriched =
            card(
                id = "trakt:next:tt1",
                source = ResumeSource.TRAKT,
                watched = 9,
                total = 16,
                remaining = 7,
                episodeTitle = "Episode Three",
                remainingMinutes = 22
            )
        val bare =
            enriched.copy(
                poster = null,
                showTitle = null,
                episodeTitle = null,
                episodesWatched = null,
                episodesTotal = null,
                episodesRemaining = null,
                remainingMinutes = null
            )

        val result =
            dedupeAndSortUpNext(
                listOf(bare),
                carriedCards = listOf(enriched)
            ).single()

        assertCountsAndDisplay("previous-rail donor", result)
    }

    @Test
    fun `chip parity is TV and phone with no X of Y on either card`() {
        val tv = source("com/kennyb1201/kbstream/ui/home/HomeScreen.kt")
        val phone = source("com/kennyb1201/kbstream/ui/mobile/HomeScreenMobile.kt")
        val tvStart = tv.indexOf("private fun CompactUpNextCard(")
        val tvEnd = tv.indexOf("\n@Composable\nprivate fun ", tvStart + 1)
            .takeIf { it > tvStart } ?: tv.length
        val tvCard = tv.substring(tvStart, tvEnd)
        val phoneStart = phone.indexOf("private fun ContinueWatchingCard(")
        val phoneEnd = phone.indexOf("\n@Composable\nprivate fun ", phoneStart + 1)
            .takeIf { it > phoneStart } ?: phone.length
        val phoneCard = phone.substring(phoneStart, phoneEnd)

        assertTrue(tvCard.contains("episodesRemaining"))
        assertTrue(tvCard.contains("takeIf { it > 0 }"))
        assertTrue(phoneCard.contains("episodesRemaining"))
        assertTrue(phoneCard.contains("takeIf { it > 0 }"))
        assertFalse("no X-of-Y count on the TV card", tvCard.contains("episodesWatchedForDisplay"))
        assertFalse("no X-of-Y count on the phone card", phoneCard.contains("episodesWatchedForDisplay"))
        assertTrue("spoiler-free gate stays on the card", tvCard.contains("hidesEpisodeIdentity"))
        assertTrue("spoiler-free gate stays on the card", phoneCard.contains("hidesEpisodeIdentity"))

        val hero = tv.substringAfter("val continueEpisodeCount =")
        assertTrue(
            "hero reads the same show-scoped fields as the chip",
            hero.substring(0, 800).contains("item.episodesWatchedForDisplay") &&
                hero.substring(0, 800).contains("item.episodesTotal")
        )
    }

    @Test
    fun `B1 diagnostics paste carries per-leg count presence aggregates`() {
        CwHistoryDiagnostics.recordCountPresence(
            mapOf(
                "total" to CwHistoryDiagnostics.CountPresence(
                    cards = 3,
                    remaining = 2,
                    watched = 2,
                    total = 2,
                    title = 1,
                    remainingZero = 1,
                    guardNulled = 1
                ),
                "trakt" to CwHistoryDiagnostics.CountPresence(
                    cards = 2,
                    remaining = 2,
                    watched = 2,
                    total = 2,
                    title = 1,
                    remainingZero = 1,
                    guardNulled = 0
                )
            )
        )
        val lines = CwHistoryDiagnostics.lines()
        assertTrue(
            lines.any { line ->
                line == "cwcounts: leg=total cards=3 remaining=2 watched=2 total=2 " +
                    "title=1 remainingZero=1 guardNulled=1"
            }
        )
        assertTrue(
            lines.any { line ->
                line == "cwcounts: leg=trakt cards=2 remaining=2 watched=2 total=2 " +
                    "title=1 remainingZero=1 guardNulled=0"
            }
        )
        assertTrue(
            "legs with no cards still print zero aggregates",
            lines.any { it.startsWith("cwcounts: leg=local cards=0 ") }
        )

        val vm = source("com/kennyb1201/kbstream/ui/home/HomeViewModel.kt")
        val recorder = vm.substringAfter("private fun recordCwLegCounts(")
            .substringBefore("private fun noteCwPublished(")
        assertTrue(recorder.contains("recordCountPresence("))
        assertTrue(recorder.contains("remainingZero = cards.count"))
        assertTrue(recorder.contains("guardNulled = cards.count"))
        assertTrue(recorder.contains("title = cards.count"))
    }

    private fun assertCountsAndDisplay(label: String, card: UpNextItem) {
        assertEquals("$label: watched", 9, card.episodesWatched)
        assertEquals("$label: total", 16, card.episodesTotal)
        assertEquals("$label: remaining chip", 7, card.episodesRemaining)
        assertEquals("$label: hero watched", 9, card.episodesWatchedForDisplay)
        assertEquals("$label: time left carried", 22, card.remainingMinutes)
        assertTrue("$label: poster carried", !card.poster.isNullOrBlank())
        assertTrue("$label: episode title carried", !card.episodeTitle.isNullOrBlank())
    }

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
}
