package com.kennyb1201.kbstream.ui.library

import com.kennyb1201.kbstream.data.bingecat.BingeCatRow
import com.kennyb1201.kbstream.data.bingecat.BingeCatSnapshot
import com.kennyb1201.kbstream.data.bingecat.BingeCatWatchedShow
import com.kennyb1201.kbstream.data.bingecat.BingeCatWatchedSnapshot
import com.kennyb1201.kbstream.data.bingecat.bingeCatCalendarShowIds
import com.kennyb1201.kbstream.data.tmdb.ResolvedEpisode
import java.io.File
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * BingeCat-only calendar coverage (spec 2026-12-16, F1).
 *
 * The calendar already read BingeCat watched history. A show followed on the
 * watchlist but never started did not enter the show set, so the premiere or
 * returning-season case a calendar exists for never appeared for a
 * BingeCat-only profile. These tests pin the candidate union, the source-fair
 * cap behavior, the fail-soft shape and the wiring that keeps one BingeCat leg.
 */
class BingeCatCalendarCoverageTest {

    private val october = YearMonth.of(2026, 10)
    private val today = LocalDate.of(2026, 10, 24)

    private fun episode(number: Int, airDate: String) = ResolvedEpisode(
        streamId = "s1e$number",
        episodeNumber = number,
        name = "Episode $number",
        overview = null,
        thumbnail = null,
        runtimeMinutes = 45,
        airDate = airDate,
        voteAverage = null
    )

    private fun row(
        title: String,
        imdb: String? = null,
        tmdb: Int? = null,
        isMovie: Boolean = false
    ) = BingeCatRow(title = title, year = 2026, tmdbId = tmdb, imdbId = imdb, isMovie = isMovie)

    private fun snapshot(
        watchlist: List<BingeCatRow> = emptyList(),
        saved: List<BingeCatRow> = emptyList()
    ) = BingeCatSnapshot(
        watchlist = watchlist,
        saved = saved,
        lists = emptyList(),
        watched = emptySet(),
        refreshedAtMs = 1L,
        profileId = "profile-1",
        mappedId = 9L
    )

    @Test
    fun `a BingeCat-only watchlisted unstarted show reaches the calendar on its TMDB date`() {
        val watched = BingeCatWatchedSnapshot(
            listOf(BingeCatWatchedShow(parentId = "tmdb:222", episodes = setOf(1 to 1)))
        )
        val lists = snapshot(watchlist = listOf(row("New Show", tmdb = 111)))

        val candidates = bingeCatCalendarShowIds(watched = watched, snapshot = lists)
        val selected = calendarCandidates(
            sources = listOf(emptyList(), emptyList(), emptyList(), emptyList(), candidates),
            cap = 300,
            priority = emptyList()
        )

        assertEquals(listOf("tmdb:222", "tmdb:111"), selected)

        val month = buildCalendarMonth(
            month = october,
            shows = listOf(
                CalendarShow(
                    showId = "tmdb:111",
                    openId = "tmdb:111",
                    title = "New Show",
                    seasons = mapOf(1 to listOf(episode(1, "2026-10-18")))
                )
            ),
            today = today
        )
        val rows = month.episodesOn(LocalDate.of(2026, 10, 18))
        assertEquals("the watchlisted show is on its TMDB air date", 1, rows.size)
        assertEquals("tmdb:111", rows.single().showId)
        assertTrue(
            "the unstarted show has no watched tint",
            watched.watchedEpisodesFor(listOf(rows.single().showId)).isEmpty()
        )
        assertEquals(
            "the watched show still tints",
            setOf(1 to 1),
            watched.watchedEpisodesFor(listOf("tmdb:222"))
        )
    }

    @Test
    fun `a show watchlisted on BingeCat and tracked on Simkl spends one slot`() {
        val lists = snapshot(watchlist = listOf(row("Shared Show", tmdb = 55)))
        val bingecat = bingeCatCalendarShowIds(watched = null, snapshot = lists)

        // The fold resolves both spellings to the same TMDB representative.
        val representatives = mapOf("tt123" to "tmdb:55")
        val sources = listOf(
            emptyList(),
            listOf("tt123"),
            emptyList(),
            emptyList(),
            bingecat
        ).map { source -> foldCalendarIds(source, representatives) }

        assertEquals(
            "one calendar show, one slot spent after the twin fold",
            listOf("tmdb:55"),
            calendarCandidates(sources = sources, cap = 300)
        )
        val month = buildCalendarMonth(
            month = october,
            shows = listOf(
                CalendarShow(
                    showId = "tmdb:55",
                    openId = "tt123",
                    title = "Shared Show",
                    seasons = mapOf(1 to listOf(episode(1, "2026-10-12")))
                )
            ),
            today = today
        )
        assertEquals(
            "the shared show keeps its TMDB date",
            1,
            month.episodesOn(LocalDate.of(2026, 10, 12)).size
        )
    }

    @Test
    fun `a long BingeCat watchlist is ordinary tail and never evicts other legs or priority`() {
        val lists = snapshot(
            watchlist = (1..400).map { index -> row("Watchlist $index", tmdb = 1000 + index) }
        )
        val bingecat = bingeCatCalendarShowIds(watched = null, snapshot = lists)
        assertEquals(400, bingecat.size)

        val order = calendarCandidates(
            sources = listOf(
                listOf("tt1"),
                listOf("tt2"),
                listOf("tt3"),
                listOf("tt4"),
                bingecat
            ),
            cap = 5,
            priority = listOf("tmdb:999")
        )

        assertEquals(
            "priority first, then every other leg before the watchlist tail repeats",
            listOf("tmdb:999", "tt1", "tt2", "tt3", "tt4", "tmdb:1001"),
            order
        )
    }

    @Test
    fun `a missing or failed BingeCat leg leaves the other legs to fill the month`() {
        val candidates = calendarCandidates(
            sources = listOf(
                listOf("tmdb:777"),
                emptyList(),
                emptyList(),
                emptyList(),
                bingeCatCalendarShowIds(null, null)
            ),
            cap = 300
        )

        assertEquals(listOf("tmdb:777"), candidates)
        val month = buildCalendarMonth(
            month = october,
            shows = listOf(
                CalendarShow(
                    showId = "tmdb:777",
                    openId = "tmdb:777",
                    title = "Other Leg Show",
                    seasons = mapOf(1 to listOf(episode(1, "2026-10-20")))
                )
            ),
            today = today
        )
        assertEquals(1, month.episodesOn(LocalDate.of(2026, 10, 20)).size)
    }

    @Test
    fun `the BingeCat calendar leg stays one bounded leg with watchlist and watched reads`() {
        val vm = source("com/kennyb1201/kbstream/ui/library/LibraryCalendarViewModel.kt")
        val leg = section(
            vm,
            "val bingeCat = async {",
            "// All eight are already running"
        )

        assertEquals(
            "one BingeCat leg, one timeout, one ledger entry",
            1,
            leg.count("calendarLeg(\"bingecat shows\", legs)")
        )
        assertTrue(
            "the existing snapshot serves the watchlist/saved rows",
            leg.contains("bingeCatRepository.snapshot()")
        )
        assertTrue(
            "the existing watched timeline still serves watched shows and tinting",
            leg.contains("bingeCatRepository.watchedHistorySnapshot()")
        )
        assertTrue(
            "the leg is only counted failed when both halves answer nothing",
            leg.contains("if (lists == null && watched == null)")
        )
        assertTrue(
            "the candidate union is deduped inside the leg before the cross-source fold",
            vm.contains("val bingecat = bingeCatCalendarShowIds(bingeCatSnapshot, bingeCatLists)")
        )
        assertTrue(
            "watchlist shows join the same source list as watched shows, not priority",
            vm.contains("sources = listOf(local, simkl, mdbList, trakt, bingecat, watchlistMovies)") &&
                !vm.contains("bingecatWatchlistCandidates")
        )
    }

    @Test
    fun `the calendar diagnostics count the BingeCat leg without ids`() {
        val vm = source("com/kennyb1201/kbstream/ui/library/LibraryCalendarViewModel.kt")
        val stats = section(vm, "override fun cacheStats(): String =", "/** Drops every per-profile fact")

        assertTrue(
            "the existing calendar cache line carries watched, watchlist and admitted counts",
            stats.contains("\" bingecat watched=\$bingecatWatchedCount\"") &&
                stats.contains("\" watchlist=\$bingecatWatchlistCount admitted=\$bingecatAdmittedCount\"")
        )
        assertFalse("no show ids or tokens are printed", stats.contains("showIds"))
        assertTrue(
            "the counts reset with the rest of the per-profile state",
            vm.contains("bingecatWatchedCount = 0") &&
                vm.contains("bingecatWatchlistCount = 0") &&
                vm.contains("bingecatAdmittedCount = 0")
        )
    }

    @Test
    fun `calendar rows pass the kids ceiling for every source`() {
        val vm = source("com/kennyb1201/kbstream/ui/library/LibraryCalendarViewModel.kt")
        val show = section(vm, "private suspend fun calendarShowFor(", "private fun announcedNextEpisode(")

        assertTrue(
            "the ceiling check sits on the single calendar row assembly path",
            show.contains("kidsCeiling: Int? = calendarCeiling") &&
                show.replace(Regex("\\s+"), " ").contains(
                    "!KidsMode.allowed( kidsCeiling, detail.certificationUsOnly( isMovie = isMovieCandidate, region = AppRegion.selected(appContext) ) )"
                ) &&
                show.contains("return Result.success(null)")
        )
    }

    private fun source(relative: String): String {
        val file = File(findSourceRoot(), relative)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun section(text: String, startMarker: String, endMarker: String): String {
        val start = text.indexOf(startMarker)
        assertTrue("$startMarker is missing", start >= 0)
        val end = text.indexOf(endMarker, start + startMarker.length)
        assertTrue("$endMarker must follow $startMarker", end > start)
        return text.substring(start, end)
    }

    private fun String.count(needle: String): Int {
        var total = 0
        var index = indexOf(needle)
        while (index >= 0) {
            total++
            index = indexOf(needle, index + needle.length)
        }
        return total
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
        throw AssertionError("main source root not found walking up from " + System.getProperty("user.dir"))
    }
}
