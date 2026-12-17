package com.kennyb1201.kbstream.ui.search

import com.kennyb1201.kbstream.data.addon.MetaPreview
import com.kennyb1201.kbstream.data.library.TasteSignals
import com.kennyb1201.kbstream.data.reporting.TvdbSearchDiagnostics
import com.kennyb1201.kbstream.data.tvdb.TvdbSearchHit
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** TVDB merged search: dedupe, rank, source tiebreak, and wiring (spec 2026-12-16). */
class TvdbSearchMergeTest {

    private fun card(
        id: Int,
        type: String = "series",
        name: String = "Title $id",
        year: Int? = 2002,
        source: SearchTitleSource = SearchTitleSource.TMDB,
        matchBand: Int? = null,
        sourceOrder: Int = 0
    ) = SearchTitleResult(
        id = "tmdb:$id",
        type = type,
        name = name,
        poster = null,
        year = year,
        meta = MetaPreview(id = "tmdb:$id", type = type, name = name),
        source = source,
        matchBand = matchBand,
        sourceOrder = sourceOrder
    )

    private fun hit(
        tvdbId: Int = 1,
        type: String = "series",
        name: String = "Firefly",
        aliases: List<String> = emptyList(),
        year: Int? = 2002,
        imdbId: String? = null,
        tmdbId: Int? = null
    ) = TvdbSearchHit(
        tvdbId = tvdbId,
        type = type,
        name = name,
        aliases = aliases,
        year = year,
        posterUrl = "https://art.example/$tvdbId.jpg",
        imdbId = imdbId,
        tmdbId = tmdbId
    )

    private fun evidence(
        existing: List<SearchTitleResult> = listOf(card(100, name = "Firefly")),
        resolved: Map<String, String> = emptyMap()
    ) = buildTvdbDedupeEvidence(existing, TmdbDedupIndex(), resolved)

    @Test
    fun `remote tmdb id of the same type is a duplicate`() {
        val ev = evidence()
        assertTrue(tvdbHitIsDuplicate(hit(name = "Other", year = 1999, tmdbId = 100), 100, ev))
        assertFalse(
            "a movie id must not dedupe a series id",
            tvdbHitIsDuplicate(hit(type = "movie", tmdbId = 100), 100, ev)
        )
    }

    @Test
    fun `name and year matches and a remake with a different year does not`() {
        val ev = evidence()
        assertTrue(tvdbHitIsDuplicate(hit(name = "firefly", year = 2002), null, ev))
        assertFalse(
            "same name, different year is a remake and must stay",
            tvdbHitIsDuplicate(hit(name = "Firefly", year = 2020), null, ev)
        )
        assertFalse(
            "no year means no positive evidence",
            tvdbHitIsDuplicate(hit(name = "Firefly", year = null), null, ev)
        )
    }

    @Test
    fun `an alias name plus year matches an existing card`() {
        val ev = evidence()
        assertTrue(
            tvdbHitIsDuplicate(
                hit(name = "Canonical", aliases = listOf("Firefly"), year = 2002),
                null,
                ev
            )
        )
    }

    @Test
    fun `known imdb id on an existing card is positive evidence`() {
        val ev = evidence(resolved = mapOf("series::100" to "tt0303461"))
        assertTrue(tvdbHitIsDuplicate(hit(imdbId = "tt0303461"), null, ev))
    }

    @Test
    fun `a duplicate teaches the index its tvdb and imdb ids`() {
        val ev = evidence()
        val hit = hit(tvdbId = 9, tmdbId = 100, imdbId = "tt0303461")
        val learned = ev.learningDuplicate(hit, 100)
        assertTrue("series:tvdb:9" in learned.ids)
        assertTrue("series:tmdb:100" in learned.ids)
        assertTrue("series:tt0303461" in learned.ids)
        assertTrue(
            "the learned index catches another hit carrying the same tvdb id",
            tvdbHitIsDuplicate(hit(tvdbId = 9, name = "Another"), null, learned)
        )
    }

    @Test
    fun `an exact alias hit lands after TMDB exact and before TMDB prefix`() {
        val tmdb = listOf(
            card(1, name = "Alias", year = 2020),
            card(2, name = "Alias Two", year = 2021),
            card(3, name = "The Alias", year = 2022)
        )
        val tvdbHit = hit(tmdbId = 50, name = "Different Canonical", aliases = listOf("Alias"))
        val tvdbCard = tvdbSearchCard("Alias", tvdbHit, 50)
        assertEquals("Different Canonical", tvdbCard.name)
        assertEquals("tmdb:50", tvdbCard.id)
        assertEquals("tmdb:50", tvdbCard.meta.id)
        assertEquals(100, tvdbCard.matchBand)
        assertTrue(tvdbCard.fromTvdb)

        val merged = mergeTvdbCardsRanked(tmdb, listOf(tvdbCard), "alias")
        assertEquals(
            listOf("tmdb:1", "tmdb:50", "tmdb:2", "tmdb:3"),
            merged.map { it.id }
        )

        val sorted = sortTitles(
            listOf(merged[2], merged[1], merged[0], merged[3]),
            TitleSort.BEST_MATCH,
            "alias",
            TasteSignals.Snapshot()
        )
        assertEquals(
            "BEST_MATCH keeps TMDB first in the same band and keeps TMDB order",
            listOf("tmdb:1", "tmdb:50", "tmdb:2", "tmdb:3"),
            sorted.map { it.id }
        )
    }

    @Test
    fun `TMDB relative order is identical with the TVDB leg off or on`() {
        val tmdb = listOf(
            card(1, name = "Firefly", year = 2002),
            card(2, name = "Firefly", year = 2020),
            card(3, name = "Firefly Stories", year = 2002)
        )
        val off = sortTitles(tmdb, TitleSort.BEST_MATCH, "firefly")
        val on = sortTitles(
            mergeTvdbCardsRanked(tmdb, listOf(tvdbSearchCard("firefly", hit(tmdbId = 9), 9)), "firefly"),
            TitleSort.BEST_MATCH,
            "firefly"
        )
        val onTmdb = on.filter { !it.fromTvdb }.map { it.id }
        assertEquals(off.map { it.id }, onTmdb)
        assertTrue("TMDB cards all come before the TVDB exact hit", on.indexOfFirst { it.fromTvdb } == 2)
    }

    @Test
    fun `within one TVDB band response order is kept`() {
        val first = tvdbSearchCard("alias", hit(tvdbId = 1, name = "Alias", tmdbId = 21), 21, order = 0)
        val second = tvdbSearchCard("alias", hit(tvdbId = 2, name = "Alias", tmdbId = 22), 22, order = 1)
        val merged = mergeTvdbCardsRanked(listOf(card(1, name = "Alias")), listOf(second, first), "alias")
        assertEquals(listOf("tmdb:1", "tmdb:21", "tmdb:22"), merged.map { it.id })
    }

    @Test
    fun `late cards are tail-only under best match and keep existing order`() {
        val existing = listOf(
            card(1, name = "Alias", year = 2020),
            card(2, name = "Alias Two", year = 2021)
        )
        val late = tvdbSearchCard("alias", hit(tmdbId = 50, name = "Alias"), 50, late = true)
        assertEquals(-1, late.matchBand)
        val sorted = sortTitles(existing + late, TitleSort.BEST_MATCH, "alias")
        assertEquals(
            listOf("tmdb:1", "tmdb:2", "tmdb:50"),
            sorted.map { it.id }
        )
    }

    @Test
    fun `F2 and F3 wiring pins the caps filters late append and diagnostics`() {
        val vm = source("com/kennyb1201/kbstream/ui/search/SearchViewModel.kt")
        val merge = source("com/kennyb1201/kbstream/ui/search/TvdbSearchMerge.kt")
        val tv = source("com/kennyb1201/kbstream/ui/search/SearchScreen.kt")
        val mobile = source("com/kennyb1201/kbstream/ui/mobile/SearchScreenMobile.kt")
        val diagnostics = source("com/kennyb1201/kbstream/data/reporting/Diagnostics.kt")
        val client = source("com/kennyb1201/kbstream/data/tvdb/TvdbApiClient.kt")

        assertTrue(vm.contains("tvdbQlen < TVDB_SEARCH_MIN_QUERY"))
        assertTrue(vm.contains("TvdbConfig.isConfigured(app)"))
        assertTrue(vm.contains("TvdbApiClient.isParked()"))
        assertTrue(vm.contains("withTimeoutOrNull(TVDB_SEARCH_DEADLINE_MS)"))
        assertTrue(vm.contains("const val TVDB_SEARCH_DEADLINE_MS = 4_000L"))
        assertTrue(vm.contains("const val TVDB_SEARCH_MAX_ADDED = 10"))
        assertTrue(vm.contains("remainingCap = TVDB_SEARCH_MAX_ADDED - tvdbAddedForWave"))
        assertTrue(vm.contains("val kidsAllowed = if (cards.isEmpty()) cards else titlesForProfile(cards)"))
        assertTrue(vm.contains("tmdbRepository.filterByHomeAvailabilityById("))
        assertTrue(vm.contains("releasedYear = { it.year }"))
        assertTrue(vm.contains("tmdbRepository.resolveTmdbId(imdb, hit.type)"))
        assertTrue(vm.contains("tmdbRepository.recordResolution(imdb, target, hit.type)"))
        assertTrue(vm.contains("unresolved++"))
        assertTrue(vm.contains("launchLateTvdbLeg("))
        assertTrue(vm.contains("titlesPaging.results + added"))
        assertTrue(vm.contains("resolveTmdbTitles(added)"))
        assertTrue(vm.contains("learnDedupKeys("))
        assertTrue(vm.contains("ownsTvdbLeg(query, generation)"))
        assertTrue(vm.contains("TvdbSearchDiagnostics.record(tvdbQlen, \"parked\")"))
        assertTrue(merge.contains("id = \"tmdb:\$tmdbId\""))
        assertTrue(vm.contains("val fromTvdb: Boolean get() = source != SearchTitleSource.TMDB"))

        listOf("TV" to tv, "phone" to mobile).forEach { (which, screen) ->
            assertTrue("$which shows TVDB attribution", screen.contains("TvdbAttributionLine("))
            assertTrue(
                "$which gates attribution on a TVDB card being on screen",
                screen.contains("results.any { it.fromTvdb }")
            )
        }
        assertTrue(diagnostics.contains("TvdbSearchDiagnostics.line()"))
        assertTrue(
            "a failed TVDB leg never increments the TMDB wave failure count",
            vm.substringAfter("TvdbSearchRead.Failed ->").take(200).contains("recordTvdbNotOk")
        )
        assertTrue(client.contains("source.equals(\"imdb\", ignoreCase = true)"))
        assertTrue(client.contains("source.equals(\"tmdb\", ignoreCase = true)"))
        assertFalse(
            "the TVDB search path does not log the query",
            client.substringAfter("suspend fun searchTitles(").substringBefore("suspend fun seasonTypesRead(")
                .contains("Log.")
        )
    }

    @Test
    fun `diagnostics format is one counts-only line with every required field`() {
        val line = TvdbSearchDiagnostics.format(
            qlen = 11,
            outcome = "ok",
            hits = 7,
            dup = 2,
            added = 3,
            kids = 1,
            digital = 1,
            unresolved = 1,
            late = true,
            ms = 123
        )
        assertEquals(
            "search.tvdb qlen=11 outcome=ok hits=7 dup=2 added=3 kids=1 digital=1 " +
                "unresolved=1 late=1 ms=123",
            line
        )
        assertFalse(line.contains("firefly"))
        assertFalse(line.contains("tmdb:"))
        TvdbSearchDiagnostics.record(3, "failed", ms = 5)
        assertEquals(
            "search.tvdb qlen=3 outcome=failed hits=0 dup=0 added=0 kids=0 digital=0 " +
                "unresolved=0 late=0 ms=5",
            TvdbSearchDiagnostics.line()
        )
        TvdbSearchDiagnostics.reset()
        assertNull(TvdbSearchDiagnostics.line())
    }

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            listOf("", "app/").forEach { prefix ->
                val candidate = File(dir, "${prefix}src/main/java/$relative")
                if (candidate.isFile) return candidate.readText()
            }
            dir = dir.parentFile
        }
        error("source missing: $relative")
    }
}
