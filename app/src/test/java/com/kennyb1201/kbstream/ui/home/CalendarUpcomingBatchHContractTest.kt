package com.kennyb1201.kbstream.ui.home

import com.kennyb1201.kbstream.data.airdates.AirDateCorrection
import java.io.File
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch H — Upcoming horizon, watchlist/movie digital releases, bidirectionality, AniList instants. */
class CalendarUpcomingBatchHContractTest {

    private val sourceRoot: File by lazy { findSourceRoot() }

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

    private fun source(path: String): String {
        val file = File(sourceRoot, path)
        assertTrue("source missing: $file", file.isFile)
        return file.readText()
    }

    private fun resource(locale: String): String {
        val path = if (locale == "values") "values/strings.xml" else "values-$locale/strings.xml"
        val file = File(File(sourceRoot.parentFile?.parentFile ?: sourceRoot, "res"), path)
        assertTrue("resource missing: $file", file.isFile)
        return file.readText()
    }

    @Test
    fun `Upcoming applies a 90-day horizon and keeps the 50 nearest cards`() {
        val vm = source(HOME_VM)
        assertTrue(vm.contains("MAX_UPCOMING_HORIZON_DAYS = 90L"))
        assertTrue(vm.contains("today.plusDays(MAX_UPCOMING_HORIZON_DAYS)"))
        assertTrue(vm.contains("val withinHorizon = perShow.filter"))
        assertTrue(vm.contains("withinHorizon.take(MAX_UPCOMING_TOTAL_ITEMS)"))
    }

    @Test
    fun `movie digital releases come from watchlists and are never episode rows`() {
        val vm = source(HOME_VM)
        val calendarVm = source(CALENDAR_VM)
        assertTrue(vm.contains("private suspend fun loadWatchlistMovieDigitalReleases()"))
        assertTrue(vm.contains("detail.nextDigitalReleaseDate(today)"))
        assertTrue(vm.contains("parentType = \"movie\""))
        assertTrue(vm.contains("isDigitalRelease = true"))
        assertTrue(vm.contains("AppPreferences.getHomeRailHideUpcoming(getApplication())"))
        assertTrue(vm.contains("if (hideUnreleased && movieDate.isAfter(today)) continue"))

        assertTrue(calendarVm.contains("loadCalendarWatchlistReads()"))
        assertTrue(calendarVm.contains("calendarLeg(\"watchlist shows\", legs)"))
        assertTrue(calendarVm.contains("detail.nextDigitalReleaseDate(today)"))
        assertTrue(calendarVm.contains("digitalReleaseDate = digitalDate"))
        assertTrue(calendarVm.contains("isMovie = true"))
        assertTrue(calendarVm.contains("isDigitalRelease = true") || source(CALENDAR_RULES).contains("isDigitalRelease = true"))
        assertTrue(calendarVm.contains("getHomeRailHideUpcoming(appContext)"))

        val models = source(TMDB_MODELS)
        assertTrue(models.contains("fun TmdbDetail.digitalReleaseDates()"))
        assertTrue(models.contains("fun TmdbDetail.nextDigitalReleaseDate("))
        assertTrue(models.contains("fun TmdbDetail.latestDigitalReleaseDate("))
    }

    @Test
    fun `digital release label has es de and ja parity`() {
        listOf("values", "es", "de", "ja").forEach { locale ->
            assertTrue(
                "missing calendar_badge_digital_release in $locale",
                resource(locale).contains("name=\"calendar_badge_digital_release\"")
            )
        }
        assertTrue(source(CALENDAR_PANE).contains("R.string.calendar_badge_digital_release"))
        assertTrue(source(HOME_SCREEN).contains("upcoming.isDigitalRelease"))
        assertTrue(source(LIBRARY_SCREEN).contains("navigationId.removePrefix(\"movie:\")"))
    }

    @Test
    fun `TVmaze is bidirectional and no longer skips beyond 14 days`() {
        assertEquals(
            "2026-10-15",
            AirDateCorrection.correctAirDate(
                primary = "2026-10-01",
                secondary = "2026-10-15",
                today = LocalDate.of(2026, 10, 2)
            )
        )
        assertEquals(
            "2026-09-24",
            AirDateCorrection.correctAirDate(
                primary = "2026-10-01",
                secondary = "2026-09-24",
                today = LocalDate.of(2026, 10, 2)
            )
        )
        val vm = source(HOME_VM)
        assertFalse(vm.contains("sourceCanStillChange("))
        assertFalse(vm.contains("SECOND_SOURCE_WINDOW_DAYS"))
    }

    @Test
    fun `identity strips namespace prefixes and undated never beats dated`() {
        assertEquals("123", upNextIdentifier("movie:tmdb:123"))
        assertEquals("123", upNextIdentifier("parent:movie:123"))
        assertEquals("tt123", upNextIdentifier("imdb:tt123"))
        val upcoming = source(UP_NEXT)
        assertTrue(upcoming.contains("episode.airDateEpochMs <= 0L"))
        assertTrue(upcoming.contains(".thenBy { (_, episode) -> episode.airDateEpochMs }"))
    }

    @Test
    fun `AniList exact instant is parsed and reaches the builder`() {
        val legs = source(ANIME_LEGS)
        assertTrue(legs.contains("?.optInt(\"episode\", 0)"))
        assertTrue(source(ANIME_MODEL).contains("val nextAiringEpisode: Int? = null"))
        assertTrue(source(UP_CAUGHT_UP).contains("val nextAiringAtSeconds: Long? = null"))
        val vm = source(HOME_VM)
        assertTrue(vm.contains("java.time.Instant.ofEpochSecond(seconds)"))
        assertTrue(vm.contains("nextAiringAtSeconds = candidate.nextAiringAtSeconds"))
        assertTrue(vm.contains("val animeExactDate ="))
    }

    private companion object {
        const val HOME_VM = "com/kennyb1201/kbstream/ui/home/HomeViewModel.kt"
        const val CALENDAR_VM =
            "com/kennyb1201/kbstream/ui/library/LibraryCalendarViewModel.kt"
        const val CALENDAR_RULES =
            "com/kennyb1201/kbstream/ui/library/LibraryCalendarRules.kt"
        const val TMDB_MODELS = "com/kennyb1201/kbstream/data/tmdb/TmdbModels.kt"
        const val CALENDAR_PANE =
            "com/kennyb1201/kbstream/ui/library/LibraryCalendarPane.kt"
        const val HOME_SCREEN = "com/kennyb1201/kbstream/ui/home/HomeScreen.kt"
        const val LIBRARY_SCREEN =
            "com/kennyb1201/kbstream/ui/library/LibraryScreen.kt"
        const val UP_NEXT = "com/kennyb1201/kbstream/ui/home/HomeUpNext.kt"
        const val ANIME_LEGS =
            "com/kennyb1201/kbstream/data/anime/AnimeTrackerLegs.kt"
        const val ANIME_MODEL =
            "com/kennyb1201/kbstream/data/anime/AnimeTrackerModel.kt"
        const val UP_CAUGHT_UP =
            "com/kennyb1201/kbstream/ui/home/UpcomingCaughtUp.kt"
    }
}
